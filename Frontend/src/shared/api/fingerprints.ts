import { ApiError, apiClient, apiOrigin } from "./client";
import { tenantAuthHeaders } from "./auth";
import type {
  CaptureMode,
  ConsentGivenBy,
  FingerPosition,
  Liveness,
  MissingType,
} from "@/shared/fingerprint/fingers";

// Whose fingerprints. Patients live under /api/v1/patients (PREG permissions);
// staff under /api/v1/admin/staff (org admins only), same split as documents.
export type FingerprintSubject = { kind: "patient"; id: string } | { kind: "staff"; id: string };

function basePath(subject: FingerprintSubject): string {
  return subject.kind === "patient"
    ? `/api/v1/patients/${subject.id}/fingerprints`
    : `/api/v1/admin/staff/${subject.id}/fingerprints`;
}

export interface CapturedFingerPayload {
  position: FingerPosition;
  captureMode: CaptureMode;
  image: string;
  nfiq2: number;
  liveness: Liveness;
  dpi: number;
  lowQualityReason?: string;
}

export interface MissingFingerPayload {
  position: FingerPosition;
  type: MissingType;
  note?: string;
}

export interface SaveFingerprintsPayload {
  consentGivenBy: ConsentGivenBy;
  stationId?: string;
  deviceModel?: string;
  fingers: CapturedFingerPayload[];
  missing: MissingFingerPayload[];
}

// Matches FingerprintController.FingerSummary. Never carries the image itself:
// imageId is fetched separately with fetchFingerprintImage().
export interface FingerOnFile {
  position: FingerPosition;
  status: "CAPTURED" | "MISSING" | "NOT_CAPTURED";
  imageId: string | null;
  nfiq2: number | null;
  captureMode: CaptureMode | null;
  liveness: Liveness | null;
  lowQualityReason: string | null;
  missingType: MissingType | null;
  note: string | null;
  capturedAt: string | null;
  capturedByName: string | null;
  stationId: string | null;
}

export interface FingerprintRecord {
  fingers: FingerOnFile[];
  sessionCount: number;
  lastCapturedAt: string | null;
}

export async function getFingerprints(subject: FingerprintSubject): Promise<FingerprintRecord> {
  return apiClient.get<FingerprintRecord>(basePath(subject), { headers: tenantAuthHeaders() });
}

export async function saveFingerprints(
  subject: FingerprintSubject,
  payload: SaveFingerprintsPayload,
): Promise<FingerprintRecord> {
  return apiClient.post<FingerprintRecord>(basePath(subject), payload, { headers: tenantAuthHeaders() });
}

// The image sits behind the same login as everything else and is decrypted by
// the backend on the way out, so it's fetched with the session headers and
// shown from a temporary local URL. The caller revokes it when done.
export async function fetchFingerprintImage(subject: FingerprintSubject, imageId: string): Promise<string> {
  const response = await fetch(`${apiOrigin()}${basePath(subject)}/images/${imageId}`, {
    headers: tenantAuthHeaders(),
  });
  if (!response.ok) throw new ApiError(response.statusText, response.status);
  return URL.createObjectURL(await response.blob());
}
