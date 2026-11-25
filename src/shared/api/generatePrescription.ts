import { apiClient } from "./client";
import { tenantAuthHeaders } from "./auth";

// Generate prescription (Patient Care -> Consultation), the patient's coded
// allergies, and the prescription details the pharmacy and the print use.
// Backed by co.ehealth.platform.pharmacy.prescribing.GeneratePrescriptionController.

const h = () => ({ headers: tenantAuthHeaders() });

export interface Frequency {
  code: string;
  label: string;
  // Doses a day; null when there's no daily amount to work out (stat, when needed).
  perDay: number | null;
}

export type AllergyStatus = "UNKNOWN" | "NONE_KNOWN" | "KNOWN";

export interface PatientAllergy {
  id: string;
  allergyId: string;
  code: string;
  name: string;
  reaction: string | null;
  recordedByName: string | null;
  recordedAt: string;
}

export interface AllergyRecord {
  status: AllergyStatus;
  allergies: PatientAllergy[];
  reviewedByName: string | null;
  reviewedAt: string | null;
}

export interface VitalsSummary {
  bloodPressure: string | null;
  pulse: number | null;
  respiratoryRate: number | null;
  temperature: number | null;
  spo2: number | null;
  weightKg: number | null;
  heightCm: number | null;
  glucose: number | null;
  takenAt: string;
  allergiesNoted: string | null;
}

export interface DiagnosisRef {
  id: string;
  code: string | null;
  name: string;
}

export interface Place {
  id: string;
  name: string;
  address: string | null;
  phone: string | null;
}

export interface PrescriptionContext {
  visitId: string;
  visitNumber: string;
  visitDate: string;
  patient: { id: string; name: string; mpiNumber: string; idNumber: string | null; sex: string | null; age: string; dateOfBirth: string };
  clinic: Place;
  dispensingPharmacy: Place;
  prescriber: { userId: string; name: string; designation: string | null; registration: string | null; canPrescribe: boolean };
  vitals: VitalsSummary | null;
  diagnoses: DiagnosisRef[];
  allergies: AllergyRecord;
  prescriptions: Array<{ id: string; serialNumber: string; status: string; createdAt: string; items: number }>;
  frequencies: Frequency[];
  routes: string[];
}

export interface MedicineOption {
  productId: string;
  code: string;
  name: string;
  atcCode: string | null;
  // SEALED_PACK: the quantity issued is packs; packContents doseUnits in one pack.
  baseUnit: string | null;
  doseUnit: string;
  packContents: number | null;
  available: number;
  stockLevel: "IN_STOCK" | "LOW" | "OUT";
  unitPrice: number | null;
  allergyClashes: string[];
  guidelineFor: string[];
}

export interface PrescriptionOptions {
  byDiagnosis: Array<{ diagnosisId: string; code: string | null; name: string; productIds: string[] }>;
  products: Record<string, MedicineOption>;
}

export interface PrescribeItem {
  productId: string;
  dose: string;
  frequency: string;
  durationDays: number | null;
  route: string | null;
  instructions: string | null;
  quantity: number;
  repeats: number;
  note: string | null;
  overrideReason: string | null;
}

export interface Generated {
  prescriptionId: string;
  serialNumber: string;
  visitId: string;
  pharmacyName: string;
  pharmacyTicket: string | null;
  totalCost: number;
  items: number;
  totalQuantity: number;
}

export const prescriptionContextKey = (visitId: string) => ["prescription-context", visitId] as const;

export const getPrescriptionContext = (visitId: string) =>
  apiClient.get<PrescriptionContext>(`/api/v1/visits/${visitId}/prescription/context`, h());
export const getPrescriptionOptions = (visitId: string, diagnosisIds: string[], productIds: string[]) =>
  apiClient.post<PrescriptionOptions>(`/api/v1/visits/${visitId}/prescription/options`, { diagnosisIds, productIds }, h());
export const generatePrescription = (visitId: string, body: { diagnosisIds: string[]; items: PrescribeItem[]; notes: string | null }) =>
  apiClient.post<Generated>(`/api/v1/visits/${visitId}/prescription`, body, h());

// ---- The patient's allergies ------------------------------------------------------------

export const patientAllergiesKey = (patientId: string) => ["patient-allergies", patientId] as const;
export const getPatientAllergies = (patientId: string) => apiClient.get<AllergyRecord>(`/api/v1/patients/${patientId}/allergies`, h());
export const addPatientAllergy = (patientId: string, allergyId: string, reaction: string | null) =>
  apiClient.post<AllergyRecord>(`/api/v1/patients/${patientId}/allergies`, { allergyId, reaction }, h());
export const removePatientAllergy = (patientId: string, patientAllergyId: string, reason: string) =>
  apiClient.post<AllergyRecord>(`/api/v1/patients/${patientId}/allergies/${patientAllergyId}/remove`, { reason }, h());
export const confirmNoKnownAllergies = (patientId: string) =>
  apiClient.post<AllergyRecord>(`/api/v1/patients/${patientId}/allergies/none-known`, {}, h());

export interface AllergyOption {
  id: string;
  code: string;
  name: string;
  medicines: number;
}

export const searchAllergies = (q: string) =>
  apiClient.get<{ items: AllergyOption[] }>(`/api/v1/reference/allergies?q=${encodeURIComponent(q)}&size=10`, h());

// ---- Details (pharmacy, print, labels) ---------------------------------------------------

export interface PrescriptionDetails {
  prescriptionId: string;
  notes: string | null;
  totalCost: number | null;
  diagnoses: DiagnosisRef[];
  allergiesWhenPrescribed: { status: AllergyStatus; allergies: Array<{ code: string; name: string }> } | null;
  allergiesNow: AllergyRecord;
  vitals: VitalsSummary | null;
  visitNumber: string | null;
  prescribedOnVisitNumber: string | null;
  clinicName: string | null;
  clinicAddress: string | null;
  clinicPhone: string | null;
  items: Array<{
    itemId: string;
    repeats: number;
    note: string | null;
    unitPrice: number | null;
    warning: "ALLERGY" | "OFF_GUIDELINE" | "BOTH" | null;
    warningDetail: string | null;
    overrideReason: string | null;
  }>;
}

export const prescriptionDetailsKey = (id: string) => ["prescription-details", id] as const;
export const getPrescriptionDetails = (id: string) => apiClient.get<PrescriptionDetails>(`/api/v1/prescriptions/${id}/details`, h());

export interface PrescriptionSummary {
  id: string;
  serialNumber: string;
  status: string;
  createdAt: string;
  visitNumber: string | null;
  prescribedOnVisitNumber: string | null;
  items: number;
  totalCost: number | null;
  diagnoses: string[];
}

export const getPrescriptionSummaries = (patientId: string) =>
  apiClient.get<{ items: PrescriptionSummary[] }>(`/api/v1/patients/${patientId}/prescription-summaries`, h());

// Money in rands.
export const rands = (value: number | null | undefined) =>
  value == null ? "—" : `R ${Number(value).toLocaleString("en-ZA", { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`;
