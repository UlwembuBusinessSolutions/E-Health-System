// Who may record vitals — exactly TriageService.CLINICAL_ROLES on the server.
// Everyone sees Clinical Services -> Vitals in the menu; anyone else can look
// a visit up there but is told vitals are recorded by clinical staff.
export const VITALS_ROLES = new Set([
  "Professional Nurse",
  "Doctor",
  "Clinician",
  "Occupational Health Practitioner",
]);

export function canTakeVitals(role: string | undefined): boolean {
  return role !== undefined && VITALS_ROLES.has(role);
}

// Roles whose Dashboard is the clinician one (who to see next, notes to
// sign, their appointments). Everyone else keeps the organisation dashboard.
// The server still decides what each role may see; a clinician without queue
// access falls back to the organisation dashboard.
export const CLINICIAN_DASHBOARD_ROLES = new Set([
  "Doctor",
  "Clinician",
  "Nurse",
  "Professional Nurse",
  "Occupational Nurse",
  "Occupational Health Practitioner",
]);

// Medicines & allergies (ICD-10 conditions, Link medicine, Allergies): who
// can see them and who can change them - exactly ReferenceDataController's
// VIEW_ROLES and EDIT_ROLES on the server.
export const REFERENCE_EDIT_ROLES = new Set(["ORG_ADMIN", "Doctor", "Clinician", "Pharmacist", "Pharmacy Manager"]);
export const REFERENCE_VIEW_ROLES = new Set([
  ...REFERENCE_EDIT_ROLES,
  "Professional Nurse",
  "Nurse",
  "Occupational Nurse",
  "Occupational Health Practitioner",
  "Pharmacist Assistant",
]);

const REFERRAL_MANAGEMENT_ROLES = new Set([
  "ORG_ADMIN",
  "Professional Nurse",
  "Doctor",
  "Clinician",
  "Occupational Health Practitioner",
]);

export function canManagePatientReferrals(role: string | undefined): boolean {
  return role !== undefined && REFERRAL_MANAGEMENT_ROLES.has(role);
}

export function usesClinicianDashboard(role: string | undefined): boolean {
  return role !== undefined && CLINICIAN_DASHBOARD_ROLES.has(role);
}
