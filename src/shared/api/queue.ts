import { apiClient } from "./client";
import { tenantAuthHeaders } from "./auth";
import type { ServiceStream } from "./visits";

// RECQ-US-001/002/004/005 + the out-and-back recall flow. Matches
// QueueController field-for-field.
export type TokenPriority = "EMERGENCY" | "PRIORITY" | "NORMAL";
export type TokenStatus = "ISSUED" | "CALLED" | "MISSED" | "COMPLETED" | "CANCELLED";
export type TokenType = "STANDARD" | "PHARMACY";
// One line people wait in: each stream, the pharmacy, and walk-ins who still
// have to register (QueueLane on the backend).
export type QueueLane = "REGISTRATION" | "PHARMACY" | ServiceStream;
export type VisitReason = "NEW_PROBLEM" | "FOLLOW_UP" | "MEDICATION_COLLECTION" | "ROUTINE_VISIT";
export type SmsStatus = "SENT" | "NOT_CONFIGURED" | "FAILED";
export type ManualTokenKind = "STANDARD" | "EMERGENCY" | "PHARMACY";
export type QueueActionReason =
  | "CLINICAL_CONCERN"
  | "ELDERLY_PATIENT"
  | "PREGNANCY"
  | "DISABILITY_OR_MOBILITY"
  | "YOUNG_CHILD"
  | "RETURNED_AFTER_MISSED_CALL"
  | "CLINICIAN_REQUEST"
  | "OTHER";

// tokenCode is what the ticket shows and the speaker calls (A004). visitId is
// null while a walk-in waits to be registered (awaitingRegistration).
export interface QueueToken {
  id: string;
  visitId: string | null;
  facilityId: string;
  tokenNumber: number;
  tokenPrefix: string;
  tokenCode: string;
  tokenType: TokenType;
  serviceStream: ServiceStream;
  priority: TokenPriority;
  status: TokenStatus;
  manual: boolean;
  awaitingRegistration: boolean;
  issuedAt: string;
  calledAt: string | null;
  missedAt: string | null;
  completedAt: string | null;
  cancelledAt: string | null;
  cancelReason: string | null;
  counterId: string | null;
}

// What the manual token desk captured; null for a token issued when a visit
// was started from the patient record.
export interface TokenIntake {
  visitReason: VisitReason;
  walkIn: boolean;
  firstName: string | null;
  lastName: string | null;
  idNumber: string | null;
  dateOfBirth: string | null;
  gender: "MALE" | "FEMALE" | "OTHER" | null;
  smsMobileNumber: string | null;
  smsStatus: SmsStatus | null;
  // A walk-in who came to collect medicine: registers first, then moves to the pharmacy.
  toPharmacy: boolean;
}

// The staff-facing queue view (patient name attached) — not the public
// waiting-room display RECQ-US-011 separately specifies as token-numbers-only;
// that's a different, unbuilt screen. patientId/patientMpi are null for a
// walk-in still waiting to register.
export interface QueueEntry {
  token: QueueToken;
  patientId: string | null;
  patientName: string;
  patientMpi: string | null;
  // VST261117-03; null while a walk-in waits to register (no visit yet).
  visitNumber: string | null;
  intake: TokenIntake | null;
}

export interface QueuePageResult {
  items: QueueEntry[];
  page: number;
  pageSize: number;
  totalElements: number;
  totalPages: number;
  date: string;
  today: string;
  timezone: string;
}

export interface QueueCounter {
  id: string;
  facilityId: string;
  name: string;
  waitingCount: number;
  calledTodayCount: number;
  calledTokenCode: string | null;
}

export interface QueueCountersResult {
  items: QueueCounter[];
  unassignedWaitingCount: number;
}

// Minimal patient identity used by the queue desk to issue a ticket without
// granting access to the patient's full electronic record.
export interface QueuePatientMatch {
  id: string;
  mpiNumber: string;
  firstName: string;
  lastName: string;
  dateOfBirth: string;
  gender: "MALE" | "FEMALE" | "OTHER";
  idNumber: string | null;
    archived: boolean;
}

export interface QueueFilters {
  search?: string;
  statuses?: TokenStatus[];
  priority?: TokenPriority;
  lane?: QueueLane;
  date?: string;
  page: number;
  pageSize: number;
  unassignedOnly?: boolean;
}

export interface QueueReason {
  reasonCode: QueueActionReason;
  reasonNote?: string;
}

export async function listQueueCounters(facilityId: string): Promise<QueueCountersResult> {
  const params = new URLSearchParams({ facilityId });
  const response = await apiClient.get<QueueCountersResult>(`/api/v1/queue/counters?${params}`, {
    headers: tenantAuthHeaders(),
  });
  return response;
}

export async function createQueueCounter(facilityId: string, name: string): Promise<QueueCounter> {
  return apiClient.post<QueueCounter>("/api/v1/queue/counters", { facilityId, name }, {
    headers: tenantAuthHeaders(),
  });
}

export async function assignQueueCounter(tokenId: string, counterId: string | null): Promise<QueueEntry> {
  return apiClient.patch<QueueEntry>(`/api/v1/queue/tokens/${tokenId}/counter`, { counterId }, {
    headers: tenantAuthHeaders(),
  });
}

// RECQ-US-007 — `search` matches token code/number, patient name, MPI or a
// walk-in's ID number, and is applied server-side; `lane` keeps one line.
// Omitting date follows the live queue across midnight, including unfinished earlier tickets.
export async function listQueue(facilityId: string, filters: QueueFilters): Promise<QueuePageResult> {
  const params = new URLSearchParams({ facilityId });
  if (filters.search) params.set("search", filters.search);
  for (const status of filters.statuses ?? []) params.append("status", status);
  if (filters.priority) params.set("priority", filters.priority);
  if (filters.lane) params.set("lane", filters.lane);
  if (filters.date) params.set("date", filters.date);
  if (filters.unassignedOnly) params.set("unassignedOnly", "true");
  params.set("page", String(filters.page));
  params.set("pageSize", String(filters.pageSize));
  return apiClient.get<QueuePageResult>(`/api/v1/queue?${params.toString()}`, {
    headers: tenantAuthHeaders(),
  });
}

export async function searchQueuePatients(query: string): Promise<QueuePatientMatch[]> {
  const params = new URLSearchParams({ q: query });
  const response = await apiClient.get<{ items: QueuePatientMatch[] }>(
    `/api/v1/queue/patients/search?${params.toString()}`,
    { headers: tenantAuthHeaders() },
  );
  return response.items;
}

export async function getQueuePatient(patientId: string): Promise<QueuePatientMatch> {
  return apiClient.get<QueuePatientMatch>(`/api/v1/queue/patients/${patientId}`, {
    headers: tenantAuthHeaders(),
  });
}


// RECQ-US-003 — one token's full details, for printing/reprinting its ticket
// (shared/lib/printTicket.ts). Not scoped to today: reprinting an older
// ticket is harmless even outside the live queue view.
export async function getQueueToken(tokenId: string): Promise<QueueEntry> {
  return apiClient.get<QueueEntry>(`/api/v1/queue/tokens/${tokenId}`, { headers: tenantAuthHeaders() });
}

// Reception management -> Manual token. patientId for a registered patient;
// otherwise firstName/lastName plus idNumber (or dateOfBirth when they have
// no SA ID number) for a walk-in, who then waits in the registration line.
export interface ManualTokenPayload {
  facilityId: string;
  kind: ManualTokenKind;
  patientId?: string;
  firstName?: string;
  lastName?: string;
  idNumber?: string;
  dateOfBirth?: string;
  serviceStream: ServiceStream;
  visitReason: VisitReason;
  smsMobileNumber?: string;
}

export async function createManualToken(payload: ManualTokenPayload): Promise<QueueEntry> {
  return apiClient.post<QueueEntry>("/api/v1/queue/manual-tokens", payload, { headers: tenantAuthHeaders() });
}

// A walk-in from the registration line has just been registered: link the new
// patient to the same token (same number and place in the queue).
export async function completeTokenRegistration(tokenId: string, patientId: string): Promise<QueueEntry> {
  return apiClient.post<QueueEntry>(
    `/api/v1/queue/tokens/${tokenId}/registration`,
    { patientId },
    { headers: tenantAuthHeaders() },
  );
}

// The queue page's "Boost to priority" action — changes an existing
// token's priority in place, no new token/token-number involved.
export async function updateTokenPriority(
  tokenId: string,
  priority: TokenPriority,
  reason: QueueReason,
): Promise<QueueEntry> {
  return apiClient.patch<QueueEntry>(
    `/api/v1/queue/tokens/${tokenId}/priority`,
    { priority, ...reason },
    { headers: tenantAuthHeaders() },
  );
}

export async function callToken(tokenId: string, reason?: QueueReason, counterId?: string): Promise<QueueEntry> {
  return apiClient.post<QueueEntry>(`/api/v1/queue/tokens/${tokenId}/call`, { ...reason, counterId }, {
    headers: tenantAuthHeaders(),
  });
}

export async function reactivateToken(tokenId: string, reason: QueueReason): Promise<QueueEntry> {
  return apiClient.post<QueueEntry>(`/api/v1/queue/tokens/${tokenId}/reactivate`, reason, {
    headers: tenantAuthHeaders(),
  });
}

// RECQ-US-004 — refuses (409) on an empty queue. With a lane, calls the next
// person in that line only.
export async function callNext(facilityId: string, lane?: QueueLane, counterId?: string): Promise<QueueEntry> {
  const params = new URLSearchParams({ facilityId });
  if (lane) params.set("lane", lane);
  if (counterId) params.set("counterId", counterId);
  return apiClient.post<QueueEntry>(
    `/api/v1/queue/call-next?${params.toString()}`,
    undefined,
    { headers: tenantAuthHeaders() },
  );
}

// The out-and-back scenario, step one — the patient didn't respond to the
// call.
export async function markMissed(tokenId: string): Promise<QueueEntry> {
  return apiClient.post<QueueEntry>(`/api/v1/queue/tokens/${tokenId}/missed`, undefined, {
    headers: tenantAuthHeaders(),
  });
}

export async function completeToken(tokenId: string): Promise<QueueEntry> {
  return apiClient.post<QueueEntry>(`/api/v1/queue/tokens/${tokenId}/complete`, undefined, {
    headers: tenantAuthHeaders(),
  });
}

export async function cancelToken(tokenId: string, reason: string): Promise<QueueEntry> {
  return apiClient.post<QueueEntry>(
    `/api/v1/queue/tokens/${tokenId}/cancel`,
    { reason },
    { headers: tenantAuthHeaders() },
  );
}

// Cancels this ticket and issues a brand-new one at destinationFacilityId
// against a brand-new visit — the returned QueueEntry is the NEW token, at
// the destination facility, not the one just cancelled. Only valid while
// the ticket is ISSUED, CALLED, or MISSED, same states cancelToken() allows.
export async function transferToken(
  tokenId: string,
  destinationFacilityId: string,
  reason?: string,
): Promise<QueueEntry> {
  return apiClient.post<QueueEntry>(
    `/api/v1/queue/tokens/${tokenId}/transfer`,
    { destinationFacilityId, reason },
    { headers: tenantAuthHeaders() },
  );
}
