/**
 * Talks to the scanner agent running on THIS reception PC.
 *
 *   GET http://localhost:8099/v1/health   (HTTP)       is the agent running / scanner plugged in?
 *   ws://localhost:8099/v1/scan           (WebSocket)  capture with live status updates
 */
const AGENT_URL = import.meta.env.VITE_AGENT_URL || 'http://localhost:8099';
const AGENT_WS_URL = AGENT_URL.replace(/^http/, 'ws');

export class ScannerError extends Error {
  constructor(code, message) {
    super(message);
    this.code = code;
  }
}

/** Step 1: check the agent is installed and the scanner is plugged in. */
export async function checkAgent() {
  let res;
  try {
    res = await fetch(`${AGENT_URL}/v1/health`, { signal: AbortSignal.timeout(3000) });
  } catch {
    throw new ScannerError(
      'AGENT_UNREACHABLE',
      'The scanner app is not running on this PC, or the browser blocked access to it.'
    );
  }
  if (!res.ok) throw new ScannerError('AGENT_ERROR', `Scanner app error (${res.status})`);

  const health = await res.json();
  if (!health.deviceConnected) {
    throw new ScannerError('NO_DEVICE', 'The fingerprint scanner is not plugged in.');
  }
  if (health.busy) {
    throw new ScannerError('BUSY', 'The scanner is busy with another scan.');
  }
  return health; // { agentVersion, stationId, deviceConnected, deviceModel, busy }
}

/**
 * Steps 2-7: open the WebSocket, ask for a capture, forward live updates.
 *
 * Returns { promise, cancel }. The promise resolves with:
 *   { image, width, height, dpi, quality, stationId }   (image = base64 PNG)
 */
export function startScan({ timeoutMs = 15000, onStatus, onQuality } = {}) {
  const requestId = makeId();
  let ws;
  let settled = false;
  let guard;

  const promise = new Promise((resolve, reject) => {
    const finish = (fn, value) => {
      if (settled) return;
      settled = true;
      clearTimeout(guard);
      fn(value);
      if (ws && ws.readyState <= WebSocket.OPEN) ws.close();
    };
    const fail = (code, message) => finish(reject, new ScannerError(code, message));

    // Safety net in case the agent never answers.
    guard = setTimeout(() => fail('TIMEOUT', 'No fingerprint was captured in time.'), timeoutMs + 5000);

    try {
      ws = new WebSocket(`${AGENT_WS_URL}/v1/scan`);
    } catch {
      fail('AGENT_UNREACHABLE', 'Could not connect to the scanner app.');
      return;
    }

    ws.onopen = () => ws.send(JSON.stringify({ type: 'start', requestId, timeoutMs }));

    ws.onmessage = (event) => {
      let msg;
      try {
        msg = JSON.parse(event.data);
      } catch {
        return;
      }
      if (msg.requestId !== requestId) return;

      switch (msg.type) {
        case 'status':
          onStatus?.(msg.state);
          break;
        case 'quality':
          onQuality?.({ score: msg.score, ok: msg.ok, message: msg.message });
          break;
        case 'captured':
          finish(resolve, {
            image: msg.image,
            width: msg.width,
            height: msg.height,
            dpi: msg.dpi,
            quality: msg.quality,
            stationId: msg.stationId,
          });
          break;
        case 'error':
          fail(msg.code, msg.message);
          break;
        default:
          break;
      }
    };

    ws.onerror = () => fail('AGENT_UNREACHABLE', 'Lost connection to the scanner app.');
    ws.onclose = () => fail('CONNECTION_CLOSED', 'The scanner app closed the connection.');
  });

  const cancel = () => {
    if (ws && ws.readyState === WebSocket.OPEN) {
      ws.send(JSON.stringify({ type: 'cancel', requestId }));
    }
  };

  return { promise, cancel };
}

// crypto.randomUUID only works on HTTPS pages, so fall back on plain HTTP.
function makeId() {
  if (window.isSecureContext && crypto.randomUUID) return crypto.randomUUID();
  return Date.now().toString(36) + Math.random().toString(36).slice(2, 10);
}
