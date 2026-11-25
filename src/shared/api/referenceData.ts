import { apiClient } from "./client";
import { tenantAuthHeaders } from "./auth";
import { queryString } from "./queryString";

// System Settings -> ICD-10 (Add Conditions, Link Medicine) and Allergies,
// backed by co.ehealth.platform.reference. Admin calls are /api/v1/admin/**.

export interface PageOf<T> {
  items: T[];
  page: number;
  size: number;
  totalItems: number;
  hasMore: boolean;
}

export interface Condition {
  id: string;
  name: string;
  active: boolean;
  diagnoses: number;
}

export interface DiagnosisRow {
  id: string;
  code: string | null;
  name: string;
  source: "ICD10" | "CUSTOM" | "STG";
  active: boolean;
  conditionId: string | null;
  conditionName: string | null;
  medicines: number;
  toReview: number;
}

export interface CatalogueProduct {
  id: string;
  code: string;
  name: string;
  atcCode: string | null;
  active: boolean;
}

export interface GuidelineLine {
  id: string;
  diagnosisName: string;
  diagnosisId: string;
  conditionText: string;
  atcCode: string | null;
  medicationText: string;
  status: "LINKED" | "SUGGESTED" | "UNMATCHED" | "IGNORED";
  suggested: CatalogueProduct | null;
  linked: CatalogueProduct | null;
}

export interface DiagnosisMedicines {
  diagnosis: DiagnosisRow;
  links: Array<{ product: CatalogueProduct; source: "STG" | "MANUAL"; linkedAt: string }>;
  toReview: GuidelineLine[];
}

export interface GuidelineImportSummary {
  fileName: string;
  rows: number;
  conditionsAdded: number;
  diagnosesAdded: number;
  diagnosesUpdated: number;
  medicineLines: number;
  linked: number;
  suggested: number;
  unmatched: number;
  ignored: number;
  linksAdded: number;
  keptDecisions: number;
}

export interface ImportRecord {
  kind: string;
  fileName: string;
  summary: Record<string, unknown>;
  importedBy: string | null;
  importedAt: string;
}

export interface Allergy {
  id: string;
  code: string;
  name: string;
  active: boolean;
  medicines: number;
}

export interface AllergyImportSummary {
  fileName: string;
  rows: number;
  added: number;
  updated: number;
  unchanged: number;
  skipped: number;
  problems: string[];
}

const h = () => ({ headers: tenantAuthHeaders() });
const ADMIN = "/api/v1/admin";

async function upload<T>(path: string, file: File): Promise<T> {
  const form = new FormData();
  form.append("file", file);
  return apiClient.post<T>(path, form, h());
}

// ---- Conditions ----------------------------------------------------------------

export const conditionsKey = ["admin", "icd10", "conditions"] as const;

export const listConditions = (q: string, page: number, size = 25) =>
  apiClient.get<PageOf<Condition>>(`${ADMIN}/icd10/conditions?${queryString({ q, page, size })}`, h());
export const conditionOptions = () => apiClient.get<Condition[]>(`${ADMIN}/icd10/conditions/options`, h());
export const createCondition = (name: string) => apiClient.post<Condition>(`${ADMIN}/icd10/conditions`, { name }, h());
export const updateCondition = (id: string, body: { name?: string; active?: boolean }) =>
  apiClient.patch<Condition>(`${ADMIN}/icd10/conditions/${id}`, body, h());

// ---- Diagnoses and Link Medicine --------------------------------------------------

export const diagnosesKey = ["admin", "icd10", "diagnoses"] as const;
export type DiagnosisFilter = "ALL" | "LINKED" | "NO_MEDICINES" | "TO_REVIEW";

export const listDiagnoses = (params: { q: string; conditionId?: string; filter: DiagnosisFilter; page: number; size?: number }) =>
  apiClient.get<PageOf<DiagnosisRow>>(
    `${ADMIN}/icd10/diagnoses?${queryString({ q: params.q, conditionId: params.conditionId || undefined, filter: params.filter, page: params.page, size: params.size ?? 25 })}`,
    h(),
  );
export const createDiagnosis = (body: { conditionId: string | null; name: string; code: string }) =>
  apiClient.post<DiagnosisRow>(`${ADMIN}/icd10/diagnoses`, body, h());
export const updateDiagnosis = (id: string, body: { conditionId: string | null; name?: string; code?: string; active?: boolean }) =>
  apiClient.patch<DiagnosisRow>(`${ADMIN}/icd10/diagnoses/${id}`, body, h());
export const diagnosisMedicines = (id: string) => apiClient.get<DiagnosisMedicines>(`${ADMIN}/icd10/diagnoses/${id}/medicines`, h());
export const linkMedicine = (id: string, productId: string) =>
  apiClient.post<DiagnosisMedicines>(`${ADMIN}/icd10/diagnoses/${id}/medicines`, { productId }, h());
export const unlinkMedicine = (id: string, productId: string) =>
  apiClient.delete<DiagnosisMedicines>(`${ADMIN}/icd10/diagnoses/${id}/medicines/${productId}`, h());
export const searchCatalogueProducts = (q: string) =>
  apiClient.get<CatalogueProduct[]>(`${ADMIN}/icd10/products?${queryString({ q })}`, h());

export const importGuideline = (file: File) => upload<GuidelineImportSummary>(`${ADMIN}/icd10/guideline-import`, file);
export const guidelineSummary = () =>
  apiClient.get<{ counts: { linked: number; suggested: number; unmatched: number; ignored: number }; imports: ImportRecord[] }>(
    `${ADMIN}/icd10/guideline-summary`,
    h(),
  );
export type LineStatusFilter = "TO_REVIEW" | "SUGGESTED" | "UNMATCHED" | "IGNORED" | "LINKED";
export const listGuidelineLines = (status: LineStatusFilter, q: string, page: number, size = 25) =>
  apiClient.get<PageOf<GuidelineLine>>(`${ADMIN}/icd10/guideline-lines?${queryString({ status, q, page, size })}`, h());
// sameText: the same decision for every open line naming the medicine the same way.
export const resolveGuidelineLine = (id: string, body: { action: "LINK" | "IGNORE" | "REOPEN"; productId?: string; sameText?: boolean }) =>
  apiClient.post<{ lines: number; line: GuidelineLine }>(`${ADMIN}/icd10/guideline-lines/${id}/resolve`, body, h());

// ---- Allergies ----------------------------------------------------------------------

export const allergiesKey = ["admin", "allergies"] as const;

export const listAllergies = (q: string, page: number, size = 25) =>
  apiClient.get<PageOf<Allergy>>(`${ADMIN}/allergies?${queryString({ q, page, size })}`, h());
export const createAllergy = (body: { code: string; name: string }) => apiClient.post<Allergy>(`${ADMIN}/allergies`, body, h());
export const updateAllergy = (id: string, body: { code?: string; name?: string; active?: boolean }) =>
  apiClient.patch<Allergy>(`${ADMIN}/allergies/${id}`, body, h());
export const allergyMedicines = (id: string) => apiClient.get<CatalogueProduct[]>(`${ADMIN}/allergies/${id}/medicines`, h());
export const importAllergies = (file: File) => upload<AllergyImportSummary>(`${ADMIN}/allergies/import`, file);
export const allergyImports = () => apiClient.get<ImportRecord[]>(`${ADMIN}/allergies/imports`, h());
