import { apiClient } from "./client";
import { tenantAuthHeaders } from "./auth";

// RECQ-US-008/009/010. Matches TriageController field-for-field.
export type ScoringProfile = "ADULT" | "PAEDIATRIC_OLDER_CHILD" | "PAEDIATRIC_YOUNGER_CHILD";
export type Avpu = "ALERT" | "CONFUSED" | "VOICE" | "PAIN" | "UNRESPONSIVE";
export type Mobility = "WALKING" | "MOBILE_WITH_ASSISTANCE" | "IMMOBILE";
export type OxygenSupport = "ROOM_AIR" | "SUPPLEMENTAL";
export type TriageColour = "GREEN" | "YELLOW" | "ORANGE" | "RED";
export type TriageAssessmentStatus = "ACTIVE" | "SUPERSEDED" | "ENTERED_IN_ERROR";
// PHC_VITALS: Clinical Services -> Vitals (V74), the only way vitals are taken
// now. SATS_TRIAGE: earlier readings from the emergency triage, which alone
// carry a TEWS score, colour, AVPU, mobility and oxygen support.
export type VitalsForm = "SATS_TRIAGE" | "PHC_VITALS";
export type AllergyStatus = "UNKNOWN" | "NONE_KNOWN" | "KNOWN";
export type HeadCircumferenceFinding = "NORMAL_SIZE" | "ABNORMAL_SIZE";
// A urinalysis item ticked on the form: needs intervention.
export const URINE_ABNORMAL = "ABNORMAL";

// A small, representative starter set, not the exhaustive licensed SATS
// discriminator list â€” TriageDiscriminator.java's own why-note.
export type TriageDiscriminator =
  | "CHEST_PAIN"
  | "DIFFICULTY_BREATHING"
  | "ACTIVE_BLEEDING"
  | "SUSPECTED_STROKE"
  | "ALTERED_MENTAL_STATUS"
  | "SEVERE_PAIN"
  | "SUSPECTED_FRACTURE"
  | "SEVERE_DEHYDRATION"
  | "PREGNANCY_COMPLICATION"
  | "OTHER";

export interface AdditionalObservations {
  traumaPresent?: boolean | null;
  weightKg?: number | null;
  heightCm?: number | null;
  glucoseMmolL?: number | null;
  haemoglobinGdl?: number | null;
  peakFlowLpm?: number | null;
  bmi?: number | null;
  urineProtein?: string | null;
  urineGlucose?: string | null;
  urineKetones?: string | null;
  urineBlood?: string | null;
  urineLeukocytes?: string | null;
  urineNitrites?: string | null;
  urineUrobilinogen?: string | null;
  urineBilirubin?: string | null;
  urinePh?: string | null;
  urinalysisNote?: string | null;
  pregnancyTest?: string | null;
  pregnancyWeeks?: number | null;
  rhesusFactor?: "POSITIVE" | "NEGATIVE" | "NOT_DONE" | null;
  headCircumferenceCm?: number | null;
  headCircumferenceFinding?: HeadCircumferenceFinding | null;
  headCircumferenceClinicallyIndicated?: boolean;
  muacCm?: number | null;
}

// Why vitals were taken again later in the same visit (V75). The earlier
// reading stays on the record.
export type RecaptureReason = "LONG_WAIT" | "CONDITION_CHANGED" | "CLINICIAN_REQUEST" | "OTHER";

export const RECAPTURE_REASON_LABEL: Record<RecaptureReason, string> = {
  LONG_WAIT: "Long wait",
  CONDITION_CHANGED: "Condition changed",
  CLINICIAN_REQUEST: "Doctor or clinician asked",
  OTHER: "Other",
};

export interface TriageAssessment {
  additionalObservations?: AdditionalObservations | null;
  id: string;
  visitId: string;
  form: VitalsForm;
  status: TriageAssessmentStatus;
  supersedesAssessmentId: string | null;
  correctionReason: string | null;
  emergencySign: boolean;
  emergencySignNote: string | null;
  scoringProfile: ScoringProfile | null;
  profileManuallyConfirmed: boolean;
  respiratoryRate: number | null;
  heartRate: number | null;
  systolicBp: number | null;
  diastolicBp: number | null;
  temperatureCelsius: number | null;
  spo2Percent: number | null;
  oxygenSupport: OxygenSupport | null;
  oxygenDevice: string | null;
  oxygenFlowLpm: number | null;
  avpu: Avpu | null;
  mobility: Mobility | null;
  painScore: number | null;
  painScale: string | null;
  presentingComplaint: string | null;
  outOfRangeConfirmed: boolean;
  validationWarnings: string | null;
  discriminators: TriageDiscriminator[];
  tewsScore: number | null;
  scoringVersion: string | null;
  calculatedColour: TriageColour | null;
  finalColour: TriageColour | null;
  overrideReason: string | null;
  overriddenByUserId: string | null;
  capturedByUserId: string;
  observedAt: string;
  recordedAt: string;
  vitalNotes: string | null;
  allergyStatus: AllergyStatus | null;
  allergies: string | null;
  // Set when this reading retook vitals already taken earlier in the visit.
  recaptureReason: RecaptureReason | null;
}

export interface RecordVitalsPayload {
  temperatureCelsius?: number;
  respiratoryRate?: number;
  pulseRate?: number;
  systolicBp?: number;
  diastolicBp?: number;
  observations?: AdditionalObservations;
  notes?: string;
  allergyStatus?: AllergyStatus;
  allergies?: string;
  // Send the patient on to this consultation room (one of the visit's clinic).
  consultationRoomId?: string;
  supersedesAssessmentId?: string;
  idempotencyKey: string;
  confirmOutOfRange?: boolean;
  // Required when the visit already has vitals: why they're being taken again.
  recaptureReason?: RecaptureReason;
}

// Clinical Services -> Vitals: one set of vitals for a visit. idempotencyKey is
// a fresh value per submit (a retry of the same submit keeps it, so it can
// never save twice).
export async function recordVitals(visitId: string, payload: RecordVitalsPayload): Promise<TriageAssessment> {
  return apiClient.post<TriageAssessment>(`/api/v1/visits/${visitId}/vitals`, payload, {
    headers: tenantAuthHeaders(),
  });
}

// Full history, oldest first â€” ACTIVE and corrected/superseded entries
// alike, so the timeline shows both what's current and what changed.
export async function getTriageHistory(visitId: string): Promise<TriageAssessment[]> {
  const response = await apiClient.get<{ items: TriageAssessment[] }>(`/api/v1/visits/${visitId}/triage`, {
    headers: tenantAuthHeaders(),
  });
  return response.items;
}

// A visit's readings, oldest first, with the name of whoever took each one
// (capturedByNames is keyed by capturedByUserId).
export interface VisitVitals {
  items: TriageAssessment[];
  capturedByNames: Record<string, string>;
}

export async function getVisitVitals(visitId: string): Promise<VisitVitals> {
  const response = await apiClient.get<VisitVitals>(`/api/v1/visits/${visitId}/triage`, {
    headers: tenantAuthHeaders(),
  });
  return { items: response.items, capturedByNames: response.capturedByNames ?? {} };
}

export interface PatientVitalsEntry {
  assessment: TriageAssessment;
  capturedByName: string | null;
}

export interface PatientVitalsHistoryPage {
  items: PatientVitalsEntry[];
  page: number;
  pageSize: number;
  totalElements: number;
  totalPages: number;
}

// The patient-level Vitals tab (PatientDetailPage) â€” every capture across
// every visit this patient has ever had, each one annotated with who
// captured it. `from`/`to` (yyyy-mm-dd) filter by observed date; either or
// both may be omitted to leave that side unbounded. `ascending` reverses
// the default newest-first order. Paginated the same shape listQueue()
// below already uses â€” page/pageSize in, items/page/pageSize/totalElements/
// totalPages out.
export async function getPatientVitalsHistory(
  patientId: string,
  filters?: { from?: string; to?: string; ascending?: boolean; page?: number; pageSize?: number },
): Promise<PatientVitalsHistoryPage> {
  const params = new URLSearchParams();
  if (filters?.from) params.set("from", filters.from);
  if (filters?.to) params.set("to", filters.to);
  if (filters?.ascending) params.set("ascending", "true");
  params.set("page", String(filters?.page ?? 0));
  params.set("pageSize", String(filters?.pageSize ?? 10));
  return apiClient.get<PatientVitalsHistoryPage>(`/api/v1/patients/${patientId}/vitals?${params.toString()}`, {
    headers: tenantAuthHeaders(),
  });
}

export interface VitalsAssessmentDetail {
  assessment: TriageAssessment;
  capturedByName: string | null;
  patientName: string;
  patientMpi: string | null;
}

// VitalsPrintPage â€” one assessment by id. Unlike PatientVitalsEntry above,
// this carries the patient's own name/MPI: the print page opens in a fresh
// popup with no surrounding page to show whose record it is, so that has to
// travel with the assessment itself (TriageService.getAssessment()'s own
// why-note on why this is a separate shape from the list endpoint).
export async function getVitalsAssessment(assessmentId: string): Promise<VitalsAssessmentDetail> {
  return apiClient.get<VitalsAssessmentDetail>(`/api/v1/triage/${assessmentId}`, { headers: tenantAuthHeaders() });
}

export async function getLatestTriage(visitId: string): Promise<TriageAssessment | null> {
  const response = await apiClient.get<{ item: TriageAssessment | null }>(`/api/v1/visits/${visitId}/triage/latest`, {
    headers: tenantAuthHeaders(),
  });
  return response.item;
}

// A pure mistake (wrong patient, fat-fingered) with nothing to replace â€”
// unlike capturing again with supersedesAssessmentId set, which corrects
// by replacing.
export async function markTriageEnteredInError(assessmentId: string, reason: string): Promise<TriageAssessment> {
  return apiClient.post<TriageAssessment>(
    `/api/v1/triage/${assessmentId}/entered-in-error`,
    { reason },
    { headers: tenantAuthHeaders() },
  );
}
