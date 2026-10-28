import type { SaveFingerprintsPayload } from "@/shared/api/fingerprints";
import {
  ALL_FINGERS,
  ATTEMPTS_BEFORE_ACCEPTING_POOR,
  fingerLabel,
  POOR_BELOW,
  type CaptureMode,
  type ConsentGivenBy,
  type FingerPosition,
  type Liveness,
  type MissingType,
} from "./fingers";
import type { AgentCaptureResult } from "./scannerAgent";

// What the capture screen holds before anything is saved: per finger, either a
// fresh capture or a "missing" note. Nothing here has touched the backend yet;
// the screen that owns the draft decides when to save it (right after a
// patient/staff record is created, or on "Save" from the record itself).

export interface CapturedFingerDraft {
  kind: "captured";
  position: FingerPosition;
  captureMode: CaptureMode;
  image: string;
  width: number;
  height: number;
  dpi: number;
  nfiq2: number;
  liveness: Liveness;
  // How many times this finger has been captured in this sitting.
  attempts: number;
  lowQualityReason: string;
}

export interface MissingFingerDraft {
  kind: "missing";
  position: FingerPosition;
  type: MissingType;
  note: string;
}

export type FingerDraft = CapturedFingerDraft | MissingFingerDraft;

export interface FingerprintDraft {
  consentGiven: boolean;
  consentGivenBy: ConsentGivenBy;
  fingers: Partial<Record<FingerPosition, FingerDraft>>;
  stationId?: string;
  deviceModel?: string;
}

export const EMPTY_DRAFT: FingerprintDraft = { consentGiven: false, consentGivenBy: "SUBJECT", fingers: {} };

export function draftFingers(draft: FingerprintDraft): FingerDraft[] {
  return ALL_FINGERS.map((p) => draft.fingers[p]).filter((f): f is FingerDraft => !!f);
}

export function draftHasFingers(draft: FingerprintDraft): boolean {
  return draftFingers(draft).length > 0;
}

export function isPoor(finger: FingerDraft): finger is CapturedFingerDraft {
  return finger.kind === "captured" && finger.nfiq2 < POOR_BELOW;
}

export function canAcceptPoor(finger: CapturedFingerDraft): boolean {
  return finger.attempts >= ATTEMPTS_BEFORE_ACCEPTING_POOR;
}

// Folds one placement's result into the draft, counting attempts per finger.
export function applyCapture(draft: FingerprintDraft, result: AgentCaptureResult): FingerprintDraft {
  const fingers = { ...draft.fingers };
  for (const f of result.fingers) {
    const previous = fingers[f.position];
    fingers[f.position] = {
      kind: "captured",
      position: f.position,
      captureMode: result.mode,
      image: f.image,
      width: f.width,
      height: f.height,
      dpi: f.dpi,
      nfiq2: f.nfiq2,
      liveness: f.liveness,
      attempts: previous?.kind === "captured" ? previous.attempts + 1 : 1,
      lowQualityReason: "",
    };
  }
  return { ...draft, fingers, stationId: result.stationId, deviceModel: result.deviceModel };
}

// Why the draft can't be saved yet, in words for the operator, or null when
// it can. Mirrors FingerprintService.validate() so problems show up before the
// round trip, not instead of it.
export function draftProblem(draft: FingerprintDraft): string | null {
  const fingers = draftFingers(draft);
  if (fingers.length === 0) return null;
  if (!draft.consentGiven) return "Confirm consent before the fingerprints can be saved.";
  for (const finger of fingers) {
    if (finger.kind === "captured" && finger.liveness === "FAKE") {
      return `${fingerLabel(finger.position)} was flagged as a fake finger. Capture it again.`;
    }
    if (isPoor(finger) && !finger.lowQualityReason.trim()) {
      return canAcceptPoor(finger)
        ? `${fingerLabel(finger.position)} is poor quality. Recapture it, or give a reason for keeping it.`
        : `${fingerLabel(finger.position)} is poor quality. Recapture it.`;
    }
    if (finger.kind === "missing" && finger.type === "UNABLE_TO_CAPTURE" && !finger.note.trim()) {
      return `Add a note on why ${fingerLabel(finger.position).toLowerCase()} couldn't be captured.`;
    }
  }
  return null;
}

export function toSavePayload(draft: FingerprintDraft): SaveFingerprintsPayload {
  const fingers = draftFingers(draft);
  return {
    consentGivenBy: draft.consentGivenBy,
    stationId: draft.stationId,
    deviceModel: draft.deviceModel,
    fingers: fingers
      .filter((f): f is CapturedFingerDraft => f.kind === "captured")
      .map((f) => ({
        position: f.position,
        captureMode: f.captureMode,
        image: f.image,
        nfiq2: f.nfiq2,
        liveness: f.liveness,
        dpi: f.dpi,
        lowQualityReason: f.nfiq2 < POOR_BELOW ? f.lowQualityReason.trim() : undefined,
      })),
    missing: fingers
      .filter((f): f is MissingFingerDraft => f.kind === "missing")
      .map((f) => ({ position: f.position, type: f.type, note: f.note.trim() || undefined })),
  };
}
