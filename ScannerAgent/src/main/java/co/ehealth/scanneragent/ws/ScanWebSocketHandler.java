package co.ehealth.scanneragent.ws;

import co.ehealth.scanneragent.capture.CaptureMode;
import co.ehealth.scanneragent.capture.CaptureRequest;
import co.ehealth.scanneragent.capture.CaptureResult;
import co.ehealth.scanneragent.capture.FingerPosition;
import co.ehealth.scanneragent.capture.ScanError;
import co.ehealth.scanneragent.capture.ScanException;
import co.ehealth.scanneragent.capture.ScanListener;
import co.ehealth.scanneragent.capture.ScanState;
import co.ehealth.scanneragent.config.AgentProperties;
import co.ehealth.scanneragent.driver.ScannerDriver;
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
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

// ws://127.0.0.1:8099/v1/scan — one placement per "start".
//
//   browser -> {"type":"start","requestId":"r1","mode":"RIGHT_FOUR","skip":["RIGHT_RING"],"timeoutMs":30000}
//   browser -> {"type":"start","requestId":"r2","mode":"SINGLE","finger":"LEFT_THUMB"}
//   browser -> {"type":"cancel","requestId":"r1"}
//
//   agent   -> {"type":"status","state":"WAITING_FOR_FINGERS" | "FINGERS_DETECTED" | "PROCESSING"}
//   agent   -> {"type":"preview","image":"<png>","fingerQualities":["GOOD","FAIR",...]}
//   agent   -> {"type":"fingerCount","state":"TOO_FEW_FINGERS"}
//   agent   -> {"type":"captured","mode":..,"slapImage":"<png>","fingers":[{position,image,width,height,dpi,nfiq2,liveness}],..}
//   agent   -> {"type":"error","code":"TIMEOUT","message":"..."}
//
// Every agent message echoes the requestId it belongs to.
@Component
public class ScanWebSocketHandler extends TextWebSocketHandler {

    private static final Logger log = LoggerFactory.getLogger(ScanWebSocketHandler.class);
    private static final int SEND_TIME_LIMIT_MS = 5_000;
    private static final int SEND_BUFFER_BYTES = 16 * 1024 * 1024;

    private final ScannerDriver driver;
    private final AgentProperties props;
    private final ObjectMapper json = new ObjectMapper();
    private final ExecutorService executor = Executors.newCachedThreadPool();
    private final Map<String, AtomicBoolean> activeScans = new ConcurrentHashMap<>();
    private final Map<String, WebSocketSession> sessions = new ConcurrentHashMap<>();

    public ScanWebSocketHandler(ScannerDriver driver, AgentProperties props) {
        this.driver = driver;
        this.props = props;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        sessions.put(session.getId(),
                new ConcurrentWebSocketSessionDecorator(session, SEND_TIME_LIMIT_MS, SEND_BUFFER_BYTES));
    }

    @Override
    protected void handleTextMessage(WebSocketSession raw, TextMessage message) {
        WebSocketSession session = sessions.get(raw.getId());
        String requestId = null;
        try {
            JsonNode msg = json.readTree(message.getPayload());
            requestId = msg.path("requestId").asText(null);
            switch (msg.path("type").asText()) {
                case "start" -> start(session, requestId, parse(msg));
                case "cancel" -> {
                    AtomicBoolean flag = activeScans.get(session.getId());
                    if (flag != null) {
                        flag.set(true);
                    }
                }
                default -> sendError(session, requestId, ScanError.BAD_REQUEST, "Unknown message type.");
            }
        } catch (ScanException e) {
            sendError(session, requestId, e.code(), e.getMessage());
        } catch (IOException e) {
            sendError(session, requestId, ScanError.BAD_REQUEST, "The request wasn't valid JSON.");
        }
    }

    private CaptureRequest parse(JsonNode msg) throws ScanException {
        CaptureMode mode = enumValue(CaptureMode.class, msg.path("mode").asText(null), "mode");
        List<FingerPosition> skip = new ArrayList<>();
        for (JsonNode node : msg.path("skip")) {
            skip.add(enumValue(FingerPosition.class, node.asText(), "skip"));
        }
        FingerPosition single = msg.hasNonNull("finger")
                ? enumValue(FingerPosition.class, msg.get("finger").asText(), "finger")
                : null;
        long timeoutMs = msg.path("timeoutMs").asLong(props.defaultTimeoutMs());
        return CaptureRequest.of(mode, skip, single, Duration.ofMillis(timeoutMs));
    }

    private static <E extends Enum<E>> E enumValue(Class<E> type, String value, String field) throws ScanException {
        try {
            return Enum.valueOf(type, value);
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new ScanException(ScanError.BAD_REQUEST, "Unknown " + field + ": " + value);
        }
    }

    private void start(WebSocketSession session, String requestId, CaptureRequest request) {
        if (activeScans.containsKey(session.getId()) || driver.isBusy()) {
            sendError(session, requestId, ScanError.BUSY, "A capture is already running.");
            return;
        }
        AtomicBoolean cancelled = new AtomicBoolean(false);
        activeScans.put(session.getId(), cancelled);
        executor.submit(() -> {
            try {
                ScanListener listener = new ScanListener() {
                    @Override
                    public void onStatus(ScanState state) {
                        send(session, message("status", requestId, "state", state.name()));
                    }

                    @Override
                    public void onPreview(byte[] png, List<String> fingerQualities) {
                        send(session, message("preview", requestId, "image", base64(png),
                                "fingerQualities", fingerQualities));
                    }

                    @Override
                    public void onFingerCount(String state) {
                        send(session, message("fingerCount", requestId, "state", state));
                    }
                };
                CaptureResult result = driver.capture(request, listener, cancelled);
                send(session, captured(requestId, request, result));
                log.info("Capture {} ({}) done: {}", requestId, request.mode(),
                        result.fingers().stream().map(f -> f.position() + "=" + f.nfiq2()).toList());
            } catch (ScanException e) {
                log.info("Capture {} failed: {} {}", requestId, e.code(), e.getMessage());
                sendError(session, requestId, e.code(), e.getMessage());
            } catch (RuntimeException e) {
                log.error("Capture {} failed unexpectedly", requestId, e);
                sendError(session, requestId, ScanError.SDK_ERROR, "Unexpected scanner error. Try again.");
            } finally {
                activeScans.remove(session.getId());
            }
        });
    }

    private Map<String, Object> captured(String requestId, CaptureRequest request, CaptureResult result) {
        List<Map<String, Object>> fingers = result.fingers().stream().map(f -> {
            Map<String, Object> finger = new LinkedHashMap<>();
            finger.put("position", f.position().name());
            finger.put("image", base64(f.png()));
            finger.put("width", f.width());
            finger.put("height", f.height());
            finger.put("dpi", f.dpi());
            finger.put("nfiq2", f.nfiq2());
            finger.put("liveness", f.liveness().name());
            return finger;
        }).toList();
        return message("captured", requestId,
                "mode", request.mode().name(),
                "slapImage", base64(result.slapPng()),
                "fingers", fingers,
                "deviceModel", result.deviceModel(),
                "stationId", props.stationId());
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        // Closing the tab or leaving the page stops the scanner too.
        AtomicBoolean flag = activeScans.get(session.getId());
        if (flag != null) {
            flag.set(true);
        }
        sessions.remove(session.getId());
    }

    private void sendError(WebSocketSession session, String requestId, ScanError code, String text) {
        send(session, message("error", requestId, "code", code.name(), "message", text));
    }

    private void send(WebSocketSession session, Map<String, Object> body) {
        if (session == null || !session.isOpen()) {
            return;
        }
        try {
            session.sendMessage(new TextMessage(json.writeValueAsString(body)));
        } catch (IOException | IllegalStateException e) {
            log.warn("Couldn't send to the browser: {}", e.getMessage());
        }
    }

    private static String base64(byte[] bytes) {
        return Base64.getEncoder().encodeToString(bytes);
    }

    private static Map<String, Object> message(String type, String requestId, Object... keyValues) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", type);
        m.put("requestId", requestId);
        for (int i = 0; i < keyValues.length; i += 2) {
            m.put((String) keyValues[i], keyValues[i + 1]);
        }
        return m;
    }
}
