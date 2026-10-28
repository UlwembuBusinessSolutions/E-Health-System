import type { CaptureMode, FingerPosition, Liveness } from "./fingers";

// The scanner agent (ScannerAgent/ in this repo) is a small program on the PC
// the fingerprint scanner is plugged into. A browser can't talk to a USB
// scanner itself, so the page talks to the agent on 127.0.0.1 instead:
// GET /v1/health to see whether it's there, then one WebSocket per placement.
// 127.0.0.1 rather than "localhost" on purpose: the agent only listens on
// IPv4 loopback, and "localhost" can resolve to ::1 first.
const AGENT_URL = (import.meta.env.VITE_SCANNER_AGENT_URL as string | undefined) ?? "http://127.0.0.1:8099";

export interface AgentHealth {
  agentVersion: string;
  stationId: string;
  deviceConnected: boolean;
  deviceModel: string;
  busy: boolean;
  problem: string | null;
}

export type AgentStatus =
  | { state: "checking" }
  | { state: "unreachable" }
  | { state: "no-device"; health: AgentHealth }
  | { state: "ready"; health: AgentHealth };

export async function checkAgent(): Promise<AgentStatus> {
  try {
    const response = await fetch(`${AGENT_URL}/v1/health`, { signal: AbortSignal.timeout(3000) });
    if (!response.ok) return { state: "unreachable" };
    const health = (await response.json()) as AgentHealth;
    return health.deviceConnected ? { state: "ready", health } : { state: "no-device", health };
  } catch {
    return { state: "unreachable" };
  }
}

export type ScanState = "WAITING_FOR_FINGERS" | "FINGERS_DETECTED" | "PROCESSING";

export interface CaptureProgress {
  state?: ScanState;
  // Live frame (base64 PNG) and the scanner's per-finger placement quality,
  // left to right: GOOD / FAIR / POOR / FINGER_NOT_PRESENT / INVALID_AREA_*.
  preview?: string;
  placementQualities?: string[];
  // FINGER_COUNT_OK, TOO_MANY_FINGERS, TOO_FEW_FINGERS or NON_FINGER.
  fingerCount?: string;
}

export interface AgentFinger {
  position: FingerPosition;
  image: string;
  width: number;
  height: number;
  dpi: number;
  nfiq2: number;
  liveness: Liveness;
}

export interface AgentCaptureResult {
  mode: CaptureMode;
  slapImage: string;
  fingers: AgentFinger[];
  deviceModel: string;
  stationId: string;
}

export type ScanErrorCode =
  | "NO_DEVICE"
  | "TIMEOUT"
  | "BUSY"
  | "CANCELLED"
  | "BAD_REQUEST"
  | "WRONG_FINGER_COUNT"
  | "SDK_ERROR"
  | "AGENT_UNREACHABLE";

export class ScanError extends Error {
  code: ScanErrorCode;

  constructor(code: ScanErrorCode, message: string) {
    super(message);
    this.name = "ScanError";
    this.code = code;
  }
}

export interface CaptureRequest {
  mode: CaptureMode;
  // Fingers in a slap the operator already marked missing.
  skip?: FingerPosition[];
  // The one finger, for SINGLE.
  finger?: FingerPosition;
}

let requestCounter = 0;

// One placement. Resolves with the captured fingers, rejects with a ScanError
// (TIMEOUT, WRONG_FINGER_COUNT, CANCELLED...). cancel() stops the scanner;
// closing the socket for any reason does too, on the agent's side.
export function captureFromAgent(
  request: CaptureRequest,
  onProgress: (progress: CaptureProgress) => void,
): { result: Promise<AgentCaptureResult>; cancel: () => void } {
  const requestId = `fp-${Date.now()}-${++requestCounter}`;
  const socket = new WebSocket(`${AGENT_URL.replace(/^http/, "ws")}/v1/scan`);
  let settled = false;

  const result = new Promise<AgentCaptureResult>((resolve, reject) => {
    const finish = (outcome: () => void) => {
      if (settled) return;
      settled = true;
      outcome();
      if (socket.readyState === WebSocket.OPEN) socket.close(1000);
    };

    socket.onopen = () => {
      socket.send(JSON.stringify({ type: "start", requestId, ...request }));
    };
    socket.onerror = () => {
      finish(() =>
        reject(new ScanError("AGENT_UNREACHABLE", "Couldn't reach the scanner program on this PC. Is it running?")),
      );
    };
    socket.onclose = () => {
      finish(() => reject(new ScanError("AGENT_UNREACHABLE", "The connection to the scanner program closed.")));
    };
    socket.onmessage = (event) => {
      const message = JSON.parse(event.data as string);
      if (message.requestId !== requestId) return;
      switch (message.type) {
        case "status":
          onProgress({ state: message.state });
          break;
        case "preview":
          onProgress({ preview: message.image, placementQualities: message.fingerQualities });
          break;
        case "fingerCount":
          onProgress({ fingerCount: message.state });
          break;
        case "captured":
          finish(() => resolve(message as AgentCaptureResult));
          break;
        case "error":
          finish(() => reject(new ScanError(message.code, message.message)));
          break;
      }
    };
  });

  const cancel = () => {
    if (socket.readyState === WebSocket.OPEN) {
      socket.send(JSON.stringify({ type: "cancel", requestId }));
    }
  };

  return { result, cancel };
}
