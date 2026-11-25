import { apiClient } from "./client";
import { tenantAuthHeaders } from "./auth";
import { queryString } from "./queryString";
import type { CostCentre } from "./pharmacyCostCentres";

// Pharmacy > Distributors > Demanders, backed by
// co.ehealth.platform.pharmacy.demander (DemanderController): the wards,
// outpatient clinics, consultation rooms and sub-pharmacies that requisition
// stock, and each demander's authorised items with its own min / max. Cost
// centre accounts are in pharmacyCostCentres.ts.

const BASE = "/api/v1/pharmacy/demanders";
const auth = () => ({ headers: tenantAuthHeaders() });

export type UnitType = "WARD" | "CLINIC" | "ROOM" | "SUB_PHARMACY";
export type DemanderType = "REGIONAL_PHARMACY" | "INTERNAL";
export type Authority = "LOCAL_AUTHORITY" | "PROVINCIAL" | "NATIONAL" | "PRIVATE";
export type RequisitionFrequency = "WEEKLY" | "FORTNIGHTLY" | "MONTHLY" | "ON_DEMAND";
export type RequisitionDay = "MONDAY" | "TUESDAY" | "WEDNESDAY" | "THURSDAY" | "FRIDAY";

export interface DemanderRow {
  id: string;
  code: string;
  name: string;
  description: string | null;
  unitType: UnitType;
  facilityId: string;
  clinicName: string;
  contactName: string | null;
  phone: string | null;
  storeName: string;
  dispensing: boolean;
  authorisedItems: number;
  active: boolean;
}

/** Everything the Add / Edit Demander form captures. */
export interface DemanderDetails {
  facilityId: string | null;
  unitType: UnitType;
  name: string;
  description: string | null;
  type: DemanderType | null;
  accountNumber: string | null;
  authority: Authority | null;
  level: number | null;
  storeLocationId: string | null;
  bedCount: number | null;
  dispensing: boolean;
  useMax: boolean;
  contactName: string | null;
  phone: string | null;
  fax: string | null;
  email: string | null;
  serviceBeds: number | null;
  inPatients: number | null;
  outPatients: number | null;
  population: number | null;
  pp: number | null;
  lt: number | null;
  costCentreId: string | null;
  headUserId: string | null;
  ipRanges: string[];
  restrictItems: boolean;
  allowUrgent: boolean;
  requireAuthorisation: boolean;
  transfersBetween: boolean;
  roomStock: boolean;
  requisitionFrequency: RequisitionFrequency;
  requisitionDay: RequisitionDay;
  maxRequisitionValue: number;
  notes: string | null;
}

export interface DemanderView {
  id: string;
  code: string;
  details: DemanderDetails;
  names: { clinic: string | null; store: string | null; costCentre: string | null; headName: string | null; headRole: string | null };
  costCentre: CostCentre | null;
  staffCount: number;
  authorisedItems: number;
  active: boolean;
  /** Sent back on save: a save made over someone else's change is refused. */
  version: number;
  createdAt: string;
  updatedAt: string;
}

export interface DemanderOptions {
  stores: Array<{ id: string; name: string }>;
  staff: Array<{ id: string; name: string; role: string | null }>;
  costCentres: CostCentre[];
  /** Tshwane's per-clinic "Requires Cost Center / Account". */
  requiresCostCentre: boolean;
}

export interface AuthorisedItem {
  id: string;
  description: string;
  icn: string;
  ecn: string | null;
  category: string | null;
  active: boolean;
  linked: boolean;
  min: number | null;
  max: number | null;
}

export interface LevelSuggestion {
  avgDailyConsumption: number;
  leadTimeDays: number | null;
  reviewPeriodDays: number | null;
  suggestedMin: number | null;
  suggestedMax: number | null;
}

export function listDemanders(params: { clinicId?: string; status?: "active" | "inactive" | "all"; q?: string }) {
  return apiClient.get<DemanderRow[]>(`${BASE}?${queryString(params)}`, auth());
}

export function getDemander(id: string): Promise<DemanderView> {
  return apiClient.get<DemanderView>(`${BASE}/${id}`, auth());
}

/** The stores, staff and cost centre accounts of one clinic, for the form. */
export function getDemanderOptions(facilityId: string): Promise<DemanderOptions> {
  return apiClient.get<DemanderOptions>(`${BASE}/options?${queryString({ facilityId })}`, auth());
}

export function createDemander(details: DemanderDetails): Promise<DemanderView> {
  return apiClient.post<DemanderView>(BASE, details, auth());
}

export function updateDemander(id: string, details: DemanderDetails, version: number): Promise<DemanderView> {
  return apiClient.put<DemanderView>(`${BASE}/${id}`, { ...details, version }, auth());
}

export function setDemanderActive(id: string, active: boolean): Promise<DemanderView> {
  return apiClient.post<DemanderView>(`${BASE}/${id}/active`, { active }, auth());
}

export function listAuthorisedItems(id: string): Promise<AuthorisedItem[]> {
  return apiClient.get<AuthorisedItem[]>(`${BASE}/${id}/products`, auth());
}

export function changeAuthorisedItems(id: string, link: string[], unlink: string[]) {
  return apiClient.put<{ linked: number; unlinked: number }>(`${BASE}/${id}/products`, { link, unlink }, auth());
}

export function setItemLevels(id: string, productId: string, min: number | null, max: number | null) {
  return apiClient.put<{ min: number | null; max: number | null }>(`${BASE}/${id}/products/${productId}/levels`, { min, max }, auth());
}

export function getLevelSuggestion(id: string, productId: string): Promise<LevelSuggestion> {
  return apiClient.get<LevelSuggestion>(`${BASE}/${id}/products/${productId}/suggestion`, auth());
}
