import { ApiError, apiClient, apiOrigin } from "./client";
import { tenantAuthHeaders } from "./auth";
import type { QueueToken } from "./queue";

// PREG-US-019 + RECQ-US-001. Matches VisitController field-for-field.
// NEW and FOLLOW_UP are what the desk and "Start visit" record; Add New Visit
// asks the full list (Tshwane's).
export type VisitType =
  | "NEW"
  | "FOLLOW_UP"
  | "EMERGENCY"
  | "ROUTINE_OUTPATIENT"
  | "SPECIAL_OUTPATIENT"
  | "MEDICATION_COLLECTION"
  | "ONLINE_CONSULTATION";

// A stream's code. The streams live in Settings -> Streams (useServiceStreams).
export type ServiceStream = string;

export type ReferralSource =
  | "SELF"
  | "CLINIC"
  | "COMMUNITY_HEALTH_CENTRE"
  | "HOME_BASED_CARE"
  | "HOSPITAL"
  | "NGO"
  | "EMTCT"
  | "PRIVATE_PRACTITIONER"
  | "TRADITIONAL_HEALTH_PRACTITIONER"
  | "VCT"
  | "OTHER";

// "Vital location": the vitals room first, or straight to consultation.
export type FirstStop = "VITALS" | "CONSULTATION";

// The PHC headcount age band the visit is counted in.
export type PatientCategory = "UNDER_5" | "AGE_5_TO_9" | "AGE_10_TO_19" | "AGE_20_AND_OLDER";

export type VisitSmsStatus = "PENDING" | "SENT" | "NOT_CONFIGURED" | "NO_MOBILE_NUMBER" | "INVALID_MOBILE_NUMBER" | "FAILED";

export const SERVICE_STREAM_DETAILS: Record<ServiceStream, { label: string; code: string }> = {
  GENERAL: { label: "Acute Episodic Care", code: "A" },
  CHRONIC_CARE: { label: "Chronic Care", code: "C" },
  OCCUPATIONAL_HEALTH: { label: "Occupational Health", code: "O" },
  MATERNAL_CHILD: { label: "Maternal & Child Health", code: "N" },
};

export interface Visit {
  id: string;
  // VST261117-03: VST, the date (YYMMDD) and the day's sequence in the organisation.
  visitNumber: string;
  patientId: string;
  facilityId: string;
  visitType: VisitType;
  serviceStream: ServiceStream;
  subStreamId: string | null;
  referredBy: ReferralSource | null;
  firstStop: FirstStop | null;
  // The room a patient sent straight to consultation was given.
  consultationRoomId: string | null;
  patientCategory: PatientCategory | null;
  visitDateTime: string;
  smsMobileNumber: string | null;
  smsStatus: VisitSmsStatus | null;
}

export interface CreateVisitPayload {
  patientId: string;
  facilityId: string;
  visitType: VisitType;
  serviceStream: ServiceStream;
}

export interface CreateWalkInVisitPayload {
  facilityId: string;
  visitType: VisitType;
  serviceStream: ServiceStream;
}

// Creates the visit and, in the same call, issues its queue token —
// VisitService.createVisit()'s own why-note on why this is one atomic
// hand-off rather than two separate requests.
export interface VisitWithToken {
  visit: Visit;
  token: QueueToken;
}

export async function createVisit(payload: CreateVisitPayload): Promise<VisitWithToken> {
  return apiClient.post<VisitWithToken>("/api/v1/visits", payload, { headers: tenantAuthHeaders() });
}

// Creates a walk-in visit and queue token without creating an unverified
// patient record.
export async function createWalkInVisit(payload: CreateWalkInVisitPayload): Promise<VisitWithToken> {
  return apiClient.post<VisitWithToken>("/api/v1/visits/walk-in", payload, { headers: tenantAuthHeaders() });
}


// The patient record's Visits tab — every visit this patient has ever had,
// across every facility, newest first. facilityName travels with each row
// (resolved server-side) so the page never has to look it up itself.
export interface PatientVisit {
  id: string;
  visitNumber: string;
  facilityId: string;
  facilityName: string | null;
  visitType: VisitType;
  serviceStream: ServiceStream;
  visitDateTime: string;
  transferredFromVisitId: string | null;
}

export async function getPatientVisitHistory(patientId: string): Promise<PatientVisit[]> {
  const response = await apiClient.get<{ items: PatientVisit[] }>(`/api/v1/patients/${patientId}/visits`, {
    headers: tenantAuthHeaders(),
  });
  return response.items;
}

// ---- Patient Registration -> Add New Visit -----------------------------------

export interface NewVisitContext {
  totalVisits: number;
  lastVisit: {
    visitNumber: string;
    visitDateTime: string;
    facilityName: string | null;
    visitType: VisitType;
    serviceStream: string;
  } | null;
  // An unfinished ticket at this clinic, including overnight (from the manual token
  // desk). If its visit isn't recorded yet, saving records it on that ticket.
  heldToday: { token: QueueToken; visitNumber: string | null; visitRecorded: boolean } | null;
  patientCategory: PatientCategory | null;
}

export async function getNewVisitContext(patientId: string, facilityId: string): Promise<NewVisitContext> {
  const params = new URLSearchParams({ patientId, facilityId });
  return apiClient.get<NewVisitContext>(`/api/v1/visits/new-visit/context?${params}`, { headers: tenantAuthHeaders() });
}

export interface AddVisitPayload {
  patientId: string;
  facilityId: string;
  serviceStream: string;
  subStreamId: string | null;
  visitType: VisitType;
  referredBy: ReferralSource | null;
  firstStop: FirstStop;
  // Required when firstStop is CONSULTATION: one of the clinic's rooms.
  consultationRoomId: string | null;
  // A walk-in ticket the patient already holds: the visit takes it over.
  walkInTokenId: string | null;
}

export interface AddedVisit {
  visit: Visit;
  token: QueueToken;
  streamName: string;
  subStreamName: string | null;
  consultationRoomName: string | null;
  // Recorded on the ticket the desk issued (same ticket, same visit number).
  onDeskTicket: boolean;
  // The ticket the patient was holding when they were given a new one
  // (another stream than its own, or the pharmacy); null when they keep it.
  replacedTokenCode: string | null;
}

export async function addVisit(payload: AddVisitPayload): Promise<AddedVisit> {
  return apiClient.post<AddedVisit>("/api/v1/visits/new-visit", payload, { headers: tenantAuthHeaders() });
}

// ---- Patient Registration -> Patients' Visits ---------------------------------

// Where a visit has got to, latest stage first (VisitListRepository).
export type VisitListStatus =
  | "WAITING"
  | "CALLED"
  | "MISSED"
  | "VITALS_TAKEN"
  | "IN_CONSULTATION"
  | "CONSULTED"
  | "PRESCRIBED"
  | "PARTLY_DISPENSED"
  | "DISPENSED"
  | "OUT_OF_STOCK"
  | "COMPLETED"
  | "CANCELLED";

export interface VisitListItem {
  visitId: string;
  visitNumber: string;
  visitDateTime: string;
  serviceStream: string;
  tokenCode: string | null;
  patientId: string;
  mpiNumber: string;
  firstName: string;
  lastName: string;
  status: VisitListStatus;
  consultationDate: string | null;
  consultationBy: string | null;
}

export interface VisitListPage {
  facilityId: string;
  facilityName: string;
  items: VisitListItem[];
  page: number;
  size: number;
  totalItems: number;
  totalPages: number;
  // Who consulted visits at this clinic in the range (the Staff filter).
  staff: Array<{ id: string; name: string }>;
}

export interface VisitListParams {
  facilityId: string;
  from: string; // yyyy-MM-dd, inclusive
  to: string;
  q?: string;
  staffId?: string;
  status?: VisitListStatus | "";
  page: number;
  size: number;
}

export async function listVisits(params: VisitListParams): Promise<VisitListPage> {
  const search = new URLSearchParams({
    facilityId: params.facilityId,
    from: params.from,
    to: params.to,
    page: String(params.page),
    size: String(params.size),
  });
  if (params.q) search.set("q", params.q);
  if (params.staffId) search.set("staffId", params.staffId);
  if (params.status) search.set("status", params.status);
  return apiClient.get<VisitListPage>(`/api/v1/visits/list?${search}`, { headers: tenantAuthHeaders() });
}

// The same list as a CSV file: every visit the filters match, not one page.
// apiOrigin() is needed in dev, where the API (8081) and the app (5173) are
// different origins (see exportTenantAudit()).
export async function exportVisits(params: Omit<VisitListParams, "page" | "size">): Promise<void> {
  const search = new URLSearchParams({ facilityId: params.facilityId, from: params.from, to: params.to });
  if (params.q) search.set("q", params.q);
  if (params.staffId) search.set("staffId", params.staffId);
  if (params.status) search.set("status", params.status);
  const res = await fetch(`${apiOrigin()}/api/v1/visits/list/export?${search}`, { headers: tenantAuthHeaders() });
  if (!res.ok) {
    const body = await res.json().catch(() => null);
    throw new ApiError(body?.message ?? res.statusText, res.status);
  }
  const disposition = res.headers.get("Content-Disposition") ?? "";
  const filename = /filename="?([^";]+)"?/.exec(disposition)?.[1] ?? "visits.csv";
  const url = URL.createObjectURL(await res.blob());
  const link = document.createElement("a");
  link.href = url;
  link.download = filename;
  document.body.appendChild(link);
  link.click();
  link.remove();
  URL.revokeObjectURL(url);
}

// Clinical Services -> Vitals: whose visit a number is.
export interface VisitLookup {
  visitId: string;
  visitNumber: string;
  visitDateTime: string;
  facilityId: string;
  facilityName: string;
  serviceStream: string;
  firstStop: FirstStop | null;
  consultationRoomId: string | null;
  patient: {
    id: string;
    mpiNumber: string;
    firstName: string;
    lastName: string;
    dateOfBirth: string;
    gender: "MALE" | "FEMALE" | "OTHER";
  };
  tokenCode: string | null;
  tokenStatus: string | null;
}

export async function getVisitByNumber(visitNumber: string): Promise<VisitLookup> {
  return apiClient.get<VisitLookup>(`/api/v1/visits/number/${encodeURIComponent(visitNumber.trim())}`, {
    headers: tenantAuthHeaders(),
  });
}

// One visit by id (VisitController.get()) — Take vitals on the patient record
// opens Clinical Services -> Vitals with the visit's id.
export async function getVisit(visitId: string): Promise<Visit> {
  return apiClient.get<Visit>(`/api/v1/visits/${visitId}`, { headers: tenantAuthHeaders() });
}
