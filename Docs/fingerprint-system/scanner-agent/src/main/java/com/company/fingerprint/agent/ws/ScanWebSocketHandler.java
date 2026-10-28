package com.company.fingerprint.agent.ws;

import com.company.fingerprint.agent.config.AgentProperties;
import com.company.fingerprint.agent.driver.CaptureResult;
import com.company.fingerprint.agent.driver.ScanError;
import com.company.fingerprint.agent.driver.ScanException;
import com.company.fingerprint.agent.driver.ScanListener;
import com.company.fingerprint.agent.driver.ScanState;
import com.company.fingerprint.agent.driver.ScannerDriver;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.io.IOException;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * ws://localhost:8099/v1/scan
 *
 * Browser -> agent:
 *   {"type":"start",  "requestId":"a1b2c3", "timeoutMs":15000}
 *   {"type":"cancel", "requestId":"a1b2c3"}
 *
 * Agent -> browser:
 *   {"type":"status",   "requestId":"a1b2c3", "state":"WAITING_FOR_FINGER" | "FINGER_DETECTED" | "PROCESSING"}
 *   {"type":"quality",  "requestId":"a1b2c3", "score":35, "ok":false, "message":"Press a bit firmer"}
 *   {"type":"captured", "requestId":"a1b2c3", "image":"<base64 PNG>", "width":300, "height":400,
 *                       "dpi":500, "quality":82, "stationId":"RECEPTION-01"}
 *   {"type":"error",    "requestId":"a1b2c3", "code":"TIMEOUT", "message":"..."}
 */
@Component
public class ScanWebSocketHandler extends TextWebSocketHandler {

    private static final Logger log = LoggerFactory.getLogger(ScanWebSocketHandler.class);

    private final ScannerDriver driver;
    private final AgentProperties props;
    private final ObjectMapper json = new ObjectMapper();
    private final ExecutorService executor = Executors.newCachedThreadPool();

    /** Per connection: the flag used to cancel that connection's running scan. */
    private final Map<String, AtomicBoolean> activeScans = new ConcurrentHashMap<>();
    private final Map<String, WebSocketSession> safeSessions = new ConcurrentHashMap<>();

    public ScanWebSocketHandler(ScannerDriver driver, AgentProperties props) {
        this.driver = driver;
        this.props = props;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        // Messages are sent from the capture thread, so wrap the session to make sends thread-safe.
        safeSessions.put(session.getId(), new ConcurrentWebSocketSessionDecorator(session, 5_000, 5 * 1024 * 1024));
    }

    @Override
    protected void handleTextMessage(WebSocketSession raw, TextMessage message) {
        WebSocketSession session = safeSessions.get(raw.getId());
        String requestId = null;
        try {
            JsonNode msg = json.readTree(message.getPayload());
            String type = msg.path("type").asText();
            requestId = msg.path("requestId").asText(null);

            switch (type) {
                case "start" -> startScan(session, requestId, msg.path("timeoutMs").asLong(props.defaultTimeoutMs()));
                case "cancel" -> {
                    AtomicBoolean flag = activeScans.get(session.getId());
                    if (flag != null) flag.set(true);
                }
                default -> sendError(session, requestId, ScanError.BAD_REQUEST, "Unknown message type: " + type);
            }
        } catch (IOException e) {
            sendError(session, requestId, ScanError.BAD_REQUEST, "Invalid JSON");
        }
    }

    private void startScan(WebSocketSession session, String requestId, long timeoutMs) {
        if (activeScans.containsKey(session.getId()) || driver.isBusy()) {
            sendError(session, requestId, ScanError.BUSY, "A scan is already in progress");
            return;
        }
        AtomicBoolean cancelled = new AtomicBoolean(false);
        activeScans.put(session.getId(), cancelled);

        executor.submit(() -> {
            try {
                ScanListener listener = new ScanListener() {
                    @Override
                    public void onStatus(ScanState state) {
                        send(session, msg("status", requestId, "state", state.name()));
                    }

                    @Override
                    public void onQuality(int score, boolean ok, String text) {
                        send(session, msg("quality", requestId, "score", score, "ok", ok, "message", text));
                    }
                };

                CaptureResult result = driver.capture(Duration.ofMillis(timeoutMs), listener, cancelled);

                if (result.quality() < props.minQuality()) {
                    sendError(session, requestId, ScanError.LOW_QUALITY,
                            "Quality " + result.quality() + " is below the minimum " + props.minQuality());
                    return;
                }
                send(session, msg("captured", requestId,
                        "image", Base64.getEncoder().encodeToString(result.png()),
                        "width", result.width(),
                        "height", result.height(),
                        "dpi", result.dpi(),
                        "quality", result.quality(),
                        "stationId", props.stationId()));
                log.info("Scan {} captured (quality {})", requestId, result.quality());
            } catch (ScanException e) {
                log.info("Scan {} failed: {} {}", requestId, e.code(), e.getMessage());
                sendError(session, requestId, e.code(), e.getMessage());
            } catch (Exception e) {
                log.error("Scan {} failed unexpectedly", requestId, e);
                sendError(session, requestId, ScanError.SDK_ERROR, "Unexpected scanner error");
            } finally {
                activeScans.remove(session.getId());
            }
        });
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        // Browser tab closed or navigated away: stop any scan it started.
        AtomicBoolean flag = activeScans.get(session.getId());
        if (flag != null) flag.set(true);
        safeSessions.remove(session.getId());
    }

    private void sendError(WebSocketSession session, String requestId, ScanError code, String message) {
        send(session, msg("error", requestId, "code", code.name(), "message", message));
    }

    private void send(WebSocketSession session, Map<String, Object> body) {
        if (session == null || !session.isOpen()) return;
        try {
            session.sendMessage(new TextMessage(json.writeValueAsString(body)));
        } catch (IOException e) {
            log.warn("Could not send to browser: {}", e.getMessage());
        }
    }

    private static Map<String, Object> msg(String type, String requestId, Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", type);
        m.put("requestId", requestId);
        for (int i = 0; i < kv.length; i += 2) {
            m.put((String) kv[i], kv[i + 1]);
        }
        return m;
    }
}
