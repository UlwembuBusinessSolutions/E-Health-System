// The ten fingers and the three 4-4-2 placements, shared by the capture screen
// and the record view. Names match the backend's FingerPosition and the scanner
// agent's, so a finger keeps one identity from the scanner glass to storage.

export type FingerPosition =
  | "RIGHT_THUMB"
  | "RIGHT_INDEX"
  | "RIGHT_MIDDLE"
  | "RIGHT_RING"
  | "RIGHT_LITTLE"
  | "LEFT_THUMB"
  | "LEFT_INDEX"
  | "LEFT_MIDDLE"
  | "LEFT_RING"
  | "LEFT_LITTLE";

export type CaptureMode = "RIGHT_FOUR" | "LEFT_FOUR" | "TWO_THUMBS" | "SINGLE";
export type Liveness = "LIVE" | "NOT_CHECKED" | "FAKE";
export type MissingType = "AMPUTATED" | "INJURED" | "UNABLE_TO_CAPTURE";
export type ConsentGivenBy = "SUBJECT" | "GUARDIAN";

export const RIGHT_HAND: FingerPosition[] = ["RIGHT_THUMB", "RIGHT_INDEX", "RIGHT_MIDDLE", "RIGHT_RING", "RIGHT_LITTLE"];
export const LEFT_HAND: FingerPosition[] = ["LEFT_THUMB", "LEFT_INDEX", "LEFT_MIDDLE", "LEFT_RING", "LEFT_LITTLE"];
export const ALL_FINGERS: FingerPosition[] = [...RIGHT_HAND, ...LEFT_HAND];

export interface Placement {
  mode: Exclude<CaptureMode, "SINGLE">;
  title: string;
  instruction: string;
  fingers: FingerPosition[];
}

// The 4-4-2 order: right four, left four, then both thumbs.
export const PLACEMENTS: Placement[] = [
  {
    mode: "RIGHT_FOUR",
    title: "Right hand",
    instruction: "Place the four fingers of the right hand flat on the scanner, thumb tucked away.",
    fingers: ["RIGHT_INDEX", "RIGHT_MIDDLE", "RIGHT_RING", "RIGHT_LITTLE"],
  },
  {
    mode: "LEFT_FOUR",
    title: "Left hand",
    instruction: "Place the four fingers of the left hand flat on the scanner, thumb tucked away.",
    fingers: ["LEFT_INDEX", "LEFT_MIDDLE", "LEFT_RING", "LEFT_LITTLE"],
  },
  {
    mode: "TWO_THUMBS",
    title: "Both thumbs",
    instruction: "Place both thumbs side by side on the scanner.",
    fingers: ["LEFT_THUMB", "RIGHT_THUMB"],
  },
];

export function fingerLabel(position: FingerPosition): string {
  const [hand, finger] = position.toLowerCase().split("_");
  return `${hand[0].toUpperCase()}${hand.slice(1)} ${finger}`;
}

// The finger word alone, for tiles already grouped under a hand heading.
export function fingerShortLabel(position: FingerPosition): string {
  const finger = position.split("_")[1].toLowerCase();
  return finger[0].toUpperCase() + finger.slice(1);
}

export const MISSING_LABELS: Record<MissingType, string> = {
  AMPUTATED: "Amputated",
  INJURED: "Injured or bandaged",
  UNABLE_TO_CAPTURE: "Unable to capture",
};

// NFIQ 2 bands. POOR_BELOW matches the backend's app.biometrics.min-nfiq2 and
// the scanner agent's red/green finger lights.
export const POOR_BELOW = 30;
export const GOOD_FROM = 50;
// A poor finger can be kept (with a reason) only after this many tries.
export const ATTEMPTS_BEFORE_ACCEPTING_POOR = 3;

export type QualityBand = "good" | "fair" | "poor";

export function qualityBand(nfiq2: number): QualityBand {
  if (nfiq2 < POOR_BELOW) return "poor";
  return nfiq2 >= GOOD_FROM ? "good" : "fair";
}

export const QUALITY_LABELS: Record<QualityBand, string> = { good: "Good", fair: "Fair", poor: "Poor" };
