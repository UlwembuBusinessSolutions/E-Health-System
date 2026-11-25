import { apiClient, apiOrigin, ApiError } from "./client";
import { tenantAuthHeaders } from "./auth";

// Clinical Services -> Patient Care (PatientCareController).

// ---- The visit: clinician and classifications --------------------------------

export interface VisitClassification {
  // Null on the visit's allocation (VisitCare.allocation), which isn't saved as one.
  id: string | null;
  streamCode: string;
  streamName: string;
  streamColour: string;
  // Null for a stream that has no reasons (sub-streams).
  subStreamId: string | null;
  subStreamName: string | null;
}

export interface VisitCare {
  visitId: string;
  consultationRoomName: string | null;
  clinicianUserId: string | null;
  clinicianName: string | null;
  classifications: VisitClassification[];
  // The stream and sub-stream chosen on Add New Visit: what the
  // classifications start from until the clinician saves their own.
  allocation: VisitClassification | null;
}

export interface ClinicianOption {
  id: string;
  name: string;
  designation: string | null;
}

// One stream of the classifications dialog with the reasons ticked under it.
export interface ClassificationInput {
  streamCode: string;
  subStreamIds: string[];
}

export const visitCareKey = (visitId: string) => ["visit-care", visitId] as const;

export async function getVisitCare(visitId: string): Promise<VisitCare> {
  return apiClient.get<VisitCare>(`/api/v1/visits/${visitId}/care`, { headers: tenantAuthHeaders() });
}

export async function listClinicians(facilityId: string): Promise<ClinicianOption[]> {
  const res = await apiClient.get<{ items: ClinicianOption[] }>(`/api/v1/facilities/${facilityId}/clinicians`, {
    headers: tenantAuthHeaders(),
  });
  return res.items;
}

export async function assignClinician(visitId: string, clinicianUserId: string | null): Promise<VisitCare> {
  return apiClient.put<VisitCare>(`/api/v1/visits/${visitId}/care/clinician`, { clinicianUserId }, {
    headers: tenantAuthHeaders(),
  });
}

export async function setClassifications(visitId: string, items: ClassificationInput[]): Promise<VisitCare> {
  return apiClient.put<VisitCare>(`/api/v1/visits/${visitId}/care/classifications`, { items }, {
    headers: tenantAuthHeaders(),
  });
}

// ---- Consent forms --------------------------------------------------------------

export type ConsentDecision = "CONSENT" | "REFUSAL";
export type ConsentSigner = "PATIENT" | "GUARDIAN";
export type ConsentAcknowledgement =
  | "CONDITION_EXPLAINED"
  | "REASON_EXPLAINED"
  | "NATURE_EXPLAINED"
  | "RISKS_AND_BENEFITS_EXPLAINED"
  | "QUESTIONS_ANSWERED"
  | "UNDERSTANDS_RISK_OF_REFUSING";

// Tshwane's "Refusal of clinic treatment form" wording.
export const ACKNOWLEDGEMENT_LABEL: Record<ConsentAcknowledgement, string> = {
  CONDITION_EXPLAINED: "My medical condition has been explained to me by a healthcare professional and/or key worker.",
  REASON_EXPLAINED: "The reason for and/or purpose of the recommended test, treatment or procedure has been explained to me.",
  NATURE_EXPLAINED: "The nature of the recommended test, treatment or procedure has been explained to me.",
  RISKS_AND_BENEFITS_EXPLAINED: "The risks and benefits of the recommended test, treatment or procedure have been explained to me.",
  QUESTIONS_ANSWERED: "All my questions about the recommended test, treatment or procedure have been answered appropriately.",
  UNDERSTANDS_RISK_OF_REFUSING: "I understand the risk of refusing the recommended test, treatment or procedure.",
};

// Below this age a parent or guardian signs (ConsentService.AGE_OF_OWN_CONSENT).
export const AGE_OF_OWN_CONSENT = 12;

export interface ConsentForm {
  id: string;
  visitId: string;
  visitNumber: string | null;
  decision: ConsentDecision;
  procedure: string;
  signedBy: ConsentSigner;
  guardianName: string | null;
  acknowledgements: ConsentAcknowledgement[];
  // The wording as signed, with the blanks filled in.
  statement: string;
  healthWorkerName: string | null;
  signedAt: string;
}

export interface SignConsentPayload {
  decision: ConsentDecision;
  procedure: string;
  signedBy: ConsentSigner;
  guardianName: string | null;
  acknowledgements: ConsentAcknowledgement[];
  clientSignature: Blob;
  healthWorkerSignature: Blob;
}

export const consentFormsKey = (patientId: string) => ["consent-forms", patientId] as const;

export async function listConsentForms(patientId: string): Promise<ConsentForm[]> {
  const res = await apiClient.get<{ items: ConsentForm[] }>(`/api/v1/patients/${patientId}/consent-forms`, {
    headers: tenantAuthHeaders(),
  });
  return res.items;
}

export async function signConsentForm(visitId: string, payload: SignConsentPayload): Promise<ConsentForm> {
  const form = new FormData();
  form.append("decision", payload.decision);
  form.append("procedure", payload.procedure);
  form.append("signedBy", payload.signedBy);
  if (payload.guardianName) form.append("guardianName", payload.guardianName);
  payload.acknowledgements.forEach((a) => form.append("acknowledgements", a));
  form.append("clientSignature", payload.clientSignature, "client.png");
  form.append("healthWorkerSignature", payload.healthWorkerSignature, "health-worker.png");
  return apiClient.post<ConsentForm>(`/api/v1/visits/${visitId}/consent-forms`, form, { headers: tenantAuthHeaders() });
}

// The signature image as an object URL (the endpoint needs the auth headers,
// so an <img src> can't load it directly). The caller revokes it.
export async function fetchConsentSignature(consentFormId: string, party: "CLIENT" | "HEALTH_WORKER"): Promise<string> {
  const res = await fetch(`${apiOrigin()}/api/v1/consent-forms/${consentFormId}/signatures/${party}`, {
    headers: tenantAuthHeaders(),
  });
  if (!res.ok) throw new ApiError("The signature couldn't be loaded.", res.status);
  return URL.createObjectURL(await res.blob());
}

// ---- Clinical forms (First Visit) --------------------------------------------------

// ROWS: a table the clinician adds rows to (columns: a row's fields).
// DIAGNOSES: diagnoses picked from the diagnosis catalogue.
export type FormFieldType = "YES_NO" | "CHOICE" | "MULTI" | "TEXT" | "LONG_TEXT" | "NUMBER" | "YEAR" | "DATE" | "ROWS" | "DIAGNOSES";

export interface FormField {
  key: string;
  label: string;
  type: FormFieldType;
  options?: Array<{ value: string; label: string }>;
  display?: "SELECT";
  min?: number;
  max?: number;
  // Decimal places a NUMBER takes (none: whole numbers).
  decimals?: number;
  showWhen?: { field: string; equals: string };
  // A DATE that may be later than today (a next-visit date).
  allowFuture?: boolean;
  // The fields of one row of a ROWS table.
  columns?: FormField[];
}

export interface ClinicalForm {
  code: string;
  group: string;
  title: string;
  sections: Array<{ title: string; fields: FormField[] }>;
}

export type FormRow = Record<string, string | number>;
// code and name are added by the server from the catalogue.
export interface DiagnosisPick {
  diagnosisId: string;
  code?: string | null;
  name?: string;
}
export type FormValue = string | number | string[] | FormRow[] | DiagnosisPick[];
export type FormAnswers = Record<string, FormValue>;

export interface ClinicalFormEntry {
  id: string;
  formCode: string;
  answers: FormAnswers;
  // Null when it was updated from the patient record rather than during a visit.
  visitId: string | null;
  visitNumber: string | null;
  recordedByName: string | null;
  recordedAt: string;
}

export interface PatientForms {
  forms: ClinicalForm[];
  entries: ClinicalFormEntry[];
}

export const clinicalFormsKey = (patientId: string, group: string) => ["clinical-forms", patientId, group] as const;

export async function getClinicalForms(patientId: string, group: string): Promise<PatientForms> {
  return apiClient.get<PatientForms>(
    `/api/v1/patients/${patientId}/clinical-forms?group=${encodeURIComponent(group)}`,
    { headers: tenantAuthHeaders() },
  );
}

// Saved during a visit (Patient Care), or from the patient record outside one.
export async function saveClinicalForm(
  where: { visitId: string } | { patientId: string },
  formCode: string,
  answers: FormAnswers,
): Promise<ClinicalFormEntry> {
  const path = "visitId" in where
    ? `/api/v1/visits/${where.visitId}/clinical-forms/${formCode}`
    : `/api/v1/patients/${where.patientId}/clinical-forms/${formCode}`;
  return apiClient.post<ClinicalFormEntry>(path, { answers }, { headers: tenantAuthHeaders() });
}

// Every saved version of one form, newest first.
export async function getClinicalFormHistory(patientId: string, formCode: string): Promise<ClinicalFormEntry[]> {
  const res = await apiClient.get<{ items: ClinicalFormEntry[] }>(
    `/api/v1/patients/${patientId}/clinical-forms/${formCode}/history`,
    { headers: tenantAuthHeaders() },
  );
  return res.items;
}

// ---- Consultation forms (Patient Care -> Consultation) ---------------------------------

export type ConsultationStep = "subjective" | "objective" | "assessment" | "plan";
export const CONSULTATION_STEPS: Array<{ value: ConsultationStep; label: string; letter: string }> = [
  { value: "subjective", label: "Subjective", letter: "S" },
  { value: "objective", label: "Objective", letter: "O" },
  { value: "assessment", label: "Assessment", letter: "A" },
  { value: "plan", label: "Plan", letter: "P" },
];

// A sub-form to fill in (section) or something already on the record to look at (view).
export interface ConsultationItem {
  section: string | null;
  view: "ALLERGIES" | "VITALS" | null;
  title: string;
}

export interface ConsultationFormView {
  code: string;
  title: string;
  // SOAP: the four steps; LIST: one list of sub-forms.
  layout: "SOAP" | "LIST";
  steps: Record<ConsultationStep, ConsultationItem[]> | null;
  items: ConsultationItem[] | null;
  // Tshwane items not available here yet (charts, auto-classifications).
  notYetAvailable: string[];
  // The "Stream · Reason" classifications that opened it.
  classifications: string[];
}

export interface RecordSummary {
  title: string;
  items: Array<{ label: string; value: string }>;
}

export interface ConsultationRecord {
  sectionCode: string;
  formCode: string;
  version: number;
  answers: FormAnswers;
  summary: RecordSummary;
  recordedByName: string | null;
  recordedAt: string;
  firstRecordedAt: string;
  // The latest version a clinician signed (0: never); signed when equal to version.
  signedVersion: number;
}

export interface ConsultationSignature {
  id: string;
  signerName: string;
  designation: string | null;
  sancNumber: string | null;
  hpcsaNumber: string | null;
  signedAt: string;
  sectionsSigned: number;
}

export interface VisitConsultationForms {
  visitId: string;
  patientId: string;
  // No classifications yet: the forms come from the stream reception chose.
  fromAllocation: boolean;
  classifications: Array<{ label: string; formCodes: string[]; general: boolean }>;
  forms: ConsultationFormView[];
  sections: Record<string, { code: string; title: string; shared: boolean; form: ClinicalForm }>;
  records: ConsultationRecord[];
  vitals: string | null;
  allergies: string | null;
  signatures: ConsultationSignature[];
  // Parts whose current version no one has signed.
  unsigned: number;
  canSign: boolean;
  cannotSignReason: string | null;
  // Per sub-form: what it said the last time it was recorded, at an earlier visit.
  previous: Record<string, PreviousRecord>;
  // The patient's most recent earlier visit with consultation notes.
  lastVisit: { visitId: string; visitNumber: string; visitDateTime: string; clinicName: string | null; sectionsRecorded: number } | null;
}

export interface PreviousRecord {
  sectionCode: string;
  visitId: string;
  visitNumber: string;
  visitDateTime: string;
  answers: FormAnswers;
  summary: RecordSummary;
  recordedByName: string | null;
  recordedAt: string;
  signed: boolean;
}

export const consultationFormsKey = (visitId: string) => ["consultation-forms", visitId] as const;

export async function getConsultationForms(visitId: string): Promise<VisitConsultationForms> {
  return apiClient.get<VisitConsultationForms>(`/api/v1/visits/${visitId}/consultation-forms`, { headers: tenantAuthHeaders() });
}

// baseVersion: the version the clinician opened (0 if not recorded yet); a
// save made on an older version is refused (409) instead of overwriting.
export async function saveConsultationSection(
  visitId: string,
  sectionCode: string,
  // changeReason: required when the part's current version was signed.
  body: { formCode: string; baseVersion: number; answers: FormAnswers; changeReason?: string },
): Promise<ConsultationRecord> {
  return apiClient.put<ConsultationRecord>(
    `/api/v1/visits/${visitId}/consultation-forms/sections/${encodeURIComponent(sectionCode)}`,
    body,
    { headers: tenantAuthHeaders() },
  );
}

export interface ConsultationVersion {
  version: number;
  formCode: string;
  answers: FormAnswers;
  summary: RecordSummary;
  recordedByName: string | null;
  recordedAt: string;
  changeReason: string | null;
}

// The clinician signs everything recorded on the visit's forms as it stands now.
export async function signConsultationNotes(visitId: string): Promise<ConsultationSignature> {
  return apiClient.post<ConsultationSignature>(`/api/v1/visits/${visitId}/consultation-forms/signatures`, {}, {
    headers: tenantAuthHeaders(),
  });
}

export async function getConsultationSectionHistory(visitId: string, sectionCode: string): Promise<ConsultationVersion[]> {
  const res = await apiClient.get<{ items: ConsultationVersion[] }>(
    `/api/v1/visits/${visitId}/consultation-forms/sections/${encodeURIComponent(sectionCode)}/history`,
    { headers: tenantAuthHeaders() },
  );
  return res.items;
}

export interface ProgressNotes {
  clinicName: string | null;
  clinicAddress: string | null;
  clinicPhone: string | null;
  visitNumber: string;
  visitDate: string;
  patientName: string;
  mpiNumber: string | null;
  age: string;
  sex: string | null;
  clinicianName: string | null;
  classifications: string[];
  vitals: string | null;
  allergies: string | null;
  diagnoses: string[];
  groups: Array<{
    title: string;
    classifications: string;
    sections: Array<{
      title: string;
      items: Array<{ label: string; value: string }>;
      recordedByName: string | null;
      recordedAt: string;
      version: number;
      signed: boolean;
      changeReason: string | null;
    }>;
  }>;
  signatories: Array<{ name: string; designation: string | null; sancNumber: string | null; hpcsaNumber: string | null; signedAt: string }>;
  unsigned: number;
  printedAt: string;
}

export async function getProgressNotes(visitId: string): Promise<ProgressNotes> {
  return apiClient.get<ProgressNotes>(`/api/v1/visits/${visitId}/progress-notes`, { headers: tenantAuthHeaders() });
}

export interface PatientConsultationNote {
  visitId: string;
  visitNumber: string;
  visitDateTime: string;
  clinicName: string | null;
  sectionsRecorded: number;
  lastRecordedAt: string | null;
  sectionTitles: string[];
  signed: boolean;
}

export async function getPatientConsultationNotes(patientId: string): Promise<PatientConsultationNote[]> {
  const res = await apiClient.get<{ items: PatientConsultationNote[] }>(`/api/v1/patients/${patientId}/consultation-notes`, {
    headers: tenantAuthHeaders(),
  });
  return res.items;
}

// ---- Settings -> Streams: the forms each reason opens (admin) ---------------------------

export interface ConsultationFormOption {
  code: string;
  title: string;
  forWhom: string;
}

export interface ConsultationFormLink {
  streamCode: string;
  subStreamId: string | null;
  formCodes: string[];
}

export const consultationFormLinksKey = ["admin", "consultation-forms"] as const;

export async function getConsultationFormLinks(): Promise<{ forms: ConsultationFormOption[]; links: ConsultationFormLink[] }> {
  return apiClient.get(`/api/v1/admin/consultation-forms`, { headers: tenantAuthHeaders() });
}

export async function setConsultationFormLink(link: ConsultationFormLink): Promise<ConsultationFormLink> {
  return apiClient.put<ConsultationFormLink>(`/api/v1/admin/consultation-forms/links`, link, { headers: tenantAuthHeaders() });
}
