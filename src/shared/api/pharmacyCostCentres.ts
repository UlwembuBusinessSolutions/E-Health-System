import { apiClient } from "./client";
import { tenantAuthHeaders } from "./auth";
import { queryString } from "./queryString";

// Tshwane's Settings > Accounts & Cost Centres, backed by
// co.ehealth.platform.pharmacy.demander.CostCentreController: each clinic's
// cost centre accounts, and whether a clinic's demanders must have one.

const BASE = "/api/v1/pharmacy/cost-centres";
const auth = () => ({ headers: tenantAuthHeaders() });

export interface CostCentre {
  id: string;
  facilityId: string;
  clinicName: string | null;
  /** Tshwane's "Code / Vote". */
  accountNumber: string;
  name: string;
  accountType: string | null;
  financialYear: string | null;
  annualBudget: number | null;
  subProgramme: string | null;
  description: string | null;
  active: boolean;
}

export type CostCentrePayload = Omit<CostCentre, "id" | "clinicName">;

export interface ClinicRequirement {
  facilityId: string;
  clinicName: string;
  requiresCostCentre: boolean;
}

/** One clinic's accounts, or every clinic's. */
export function listCostCentres(facilityId?: string): Promise<CostCentre[]> {
  return apiClient.get<CostCentre[]>(`${BASE}?${queryString({ facilityId })}`, auth());
}

export function addCostCentre(payload: CostCentrePayload): Promise<CostCentre> {
  return apiClient.post<CostCentre>(BASE, payload, auth());
}

export function updateCostCentre(id: string, payload: CostCentrePayload): Promise<CostCentre> {
  return apiClient.put<CostCentre>(`${BASE}/${id}`, payload, auth());
}

export function listClinicRequirements(): Promise<ClinicRequirement[]> {
  return apiClient.get<ClinicRequirement[]>(`${BASE}/requirements`, auth());
}

export function setClinicRequirement(facilityId: string, requiresCostCentre: boolean): Promise<ClinicRequirement> {
  return apiClient.put<ClinicRequirement>(`${BASE}/requirements/${facilityId}`, { requiresCostCentre }, auth());
}
