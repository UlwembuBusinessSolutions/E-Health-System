import { apiClient } from "./client";
import { tenantAuthHeaders } from "./auth";
import { queryString } from "./queryString";
import type { RequisitionDay, RequisitionFrequency, UnitType } from "./pharmacyDemanders";

// Pharmacy > Ordering & Receiving > Requisitions, backed by
// co.ehealth.platform.pharmacy.requisition (RequisitionController): a demander
// asks its clinic's store for stock, a pharmacist approves or declines it, and
// the store issues it by batch, in one go or several.

const BASE = "/api/v1/pharmacy/requisitions";
const auth = () => ({ headers: tenantAuthHeaders() });

export type RequisitionStatus = "DRAFT" | "SUBMITTED" | "APPROVED" | "PART_ISSUED" | "ISSUED" | "DECLINED" | "CANCELLED";
export type RequisitionPriority = "ROUTINE" | "URGENT" | "EMERGENCY";
export type RequisitionView = "all" | "review" | "issue" | "mine";

export interface RequisitionRow {
  id: string;
  number: string;
  status: RequisitionStatus;
  priority: RequisitionPriority;
  requiredBy: string;
  createdAt: string;
  submittedAt: string | null;
  decidedAt: string | null;
  requestedByName: string;
  demanderId: string;
  demanderName: string;
  demanderCode: string;
  unitType: UnitType;
  items: number;
  value: number;
  owedLines: number;
  restClosed: boolean;
}

export interface RequisitionPage {
  items: RequisitionRow[];
  total: number;
  counts: Record<RequisitionStatus, number>;
  queue: RequisitionRow[];
}

export interface RequisitionFilters {
  facilityId?: string;
  demanderId?: string;
  status?: RequisitionStatus;
  view?: RequisitionView;
  from?: string;
  to?: string;
  q?: string;
  page?: number;
  size?: number;
}

export interface DemanderInfo {
  id: string;
  code: string;
  name: string;
  unitType: UnitType;
  headName: string | null;
  restrictItems: boolean;
  allowUrgent: boolean;
  requireAuthorisation: boolean;
  frequency: RequisitionFrequency | null;
  day: RequisitionDay | null;
  maxValue: number | null;
}

export interface CostCentreInfo {
  id: string;
  accountNumber: string;
  name: string;
  annualBudget: number | null;
  used: number;
  remaining: number | null;
}

export interface RequisitionLineView {
  id: string;
  lineNo: number;
  productId: string;
  code: string;
  name: string;
  unit: string;
  requested: number;
  approved: number | null;
  issued: number;
  closed: number;
  outstanding: number;
  unitCost: number;
  value: number;
  reason: string | null;
  approverNote: string | null;
  wardHas: number;
  inStore: number;
  min: number | null;
  max: number | null;
  coldChain: boolean;
}

export interface IssueView {
  id: string;
  number: string;
  issuedAt: string;
  issuedByName: string;
  collectedBy: string | null;
  value: number;
  batches: { lineId: string; product: string; lotNumber: string; expiryDate: string | null; quantity: number }[];
}

export type RequisitionEventKind =
  | "CREATED" | "SUBMITTED" | "APPROVED" | "DECLINED" | "ISSUED" | "CLOSED" | "CANCELLED" | "EMAILED";

export interface RequisitionDetail {
  id: string;
  number: string;
  status: RequisitionStatus;
  priority: RequisitionPriority;
  requiredBy: string;
  offScheduleReason: string | null;
  requestedById: string;
  requestedByName: string;
  createdAt: string;
  submittedAt: string | null;
  decidedByName: string | null;
  decidedAt: string | null;
  declineReason: string | null;
  closedByName: string | null;
  closedAt: string | null;
  closeReason: string | null;
  version: number;
  value: number;
  requestedValue: number;
  clinicName: string | null;
  storeLocationId: string;
  storeName: string | null;
  demander: DemanderInfo;
  costCentre: CostCentreInfo | null;
  lines: RequisitionLineView[];
  issues: IssueView[];
  history: { at: string; kind: RequisitionEventKind; actorName: string | null; detail: string | null }[];
  actions: {
    canEdit: boolean;
    canCancel: boolean;
    canDecide: boolean;
    decideBlockedReason: string | null;
    canIssue: boolean;
    canClose: boolean;
    storeCounting: boolean;
  };
}

export interface FormProduct {
  productId: string;
  code: string;
  name: string;
  unit: string;
  wardHas: number;
  min: number | null;
  max: number | null;
  suggested: number | null;
  unitCost: number;
  authorised: boolean;
}

export interface FormOptions {
  demander: DemanderInfo;
  clinicName: string | null;
  storeName: string | null;
  costCentre: CostCentreInfo | null;
  schedule: { onSchedule: boolean; nextDue: string | null };
  authorisedItems: FormProduct[];
}

export interface RequisitionPayload {
  demanderId: string;
  priority: RequisitionPriority;
  requiredBy: string;
  offScheduleReason: string | null;
  lines: { productId: string; quantity: number; reason: string | null }[];
  submit: boolean;
}

export interface IssuePlan {
  requisitionId: string;
  number: string;
  status: RequisitionStatus;
  priority: RequisitionPriority;
  demanderName: string;
  storeName: string | null;
  storeCounting: boolean;
  version: number;
  lines: {
    lineId: string;
    productId: string;
    code: string;
    name: string;
    unit: string;
    coldChain: boolean;
    approved: number;
    issued: number;
    outstanding: number;
    inStore: number;
    lots: { batchId: string; lotNumber: string; expiryDate: string | null; available: number; daysToExpiry: number | null; shortDated: boolean }[];
    proposal: { batchId: string; quantity: number }[];
  }[];
}

export interface IssueCommand {
  lines: { lineId: string; batches: { batchId: string; quantity: number }[] }[];
  collectedBy: string | null;
  closeRest: boolean;
  closeReason: string | null;
  idempotencyKey: string;
}

export function listRequisitions(filters: RequisitionFilters) {
  return apiClient.get<RequisitionPage>(`${BASE}?${queryString({ ...filters })}`, auth());
}

export function getRequisition(id: string) {
  return apiClient.get<RequisitionDetail>(`${BASE}/${id}`, auth());
}

export function getRequisitionForm(demanderId: string) {
  return apiClient.get<FormOptions>(`${BASE}/form?${queryString({ demanderId })}`, auth());
}

export function searchRequisitionProducts(demanderId: string, q: string) {
  return apiClient.get<FormProduct[]>(`${BASE}/form/products?${queryString({ demanderId, q })}`, auth());
}

export function createRequisition(payload: RequisitionPayload) {
  return apiClient.post<RequisitionDetail>(BASE, payload, auth());
}

export function updateRequisition(id: string, payload: RequisitionPayload, version: number) {
  return apiClient.put<RequisitionDetail>(`${BASE}/${id}`, { ...payload, version }, auth());
}

export function cancelRequisition(id: string, version: number) {
  return apiClient.post<RequisitionDetail>(`${BASE}/${id}/cancel`, { version }, auth());
}

export function approveRequisition(id: string, lines: { lineId: string; quantity: number; note: string | null }[], version: number) {
  return apiClient.post<RequisitionDetail>(`${BASE}/${id}/approve`, { lines, version }, auth());
}

export function declineRequisition(id: string, reason: string, version: number) {
  return apiClient.post<RequisitionDetail>(`${BASE}/${id}/decline`, { reason, version }, auth());
}

export function getIssuePlan(id: string) {
  return apiClient.get<IssuePlan>(`${BASE}/${id}/issue-plan`, auth());
}

export function issueRequisition(id: string, command: IssueCommand) {
  return apiClient.post<{ issueId: string; issueNumber: string; requisition: RequisitionDetail }>(
    `${BASE}/${id}/issues`, command, auth());
}

export function closeRequisitionRest(id: string, reason: string, version: number) {
  return apiClient.post<RequisitionDetail>(`${BASE}/${id}/close`, { reason, version }, auth());
}

export function getCostCentreUsage(facilityId?: string) {
  return apiClient.get<Record<string, { used: number; remaining: number | null }>>(
    `/api/v1/pharmacy/cost-centres/usage?${queryString({ facilityId })}`, auth());
}
