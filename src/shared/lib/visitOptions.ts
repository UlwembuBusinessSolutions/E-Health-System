import type { FirstStop, PatientCategory, ReferralSource, VisitListStatus, VisitType } from "@/shared/api/visits";

// The choices on Patient Registration -> Add New Visit (Tshwane's lists), and
// how a visit's type, referral and headcount category read everywhere else.

export const VISIT_TYPE_OPTIONS: Array<{ value: VisitType; label: string }> = [
  { value: "NEW", label: "New visit" },
  { value: "FOLLOW_UP", label: "Follow-up visit" },
  { value: "ROUTINE_OUTPATIENT", label: "Routine out-patient" },
  { value: "SPECIAL_OUTPATIENT", label: "Special out-patient" },
  { value: "MEDICATION_COLLECTION", label: "Medication collection" },
  { value: "EMERGENCY", label: "Emergency treatment" },
  { value: "ONLINE_CONSULTATION", label: "Online consultation" },
];

export const VISIT_TYPE_LABEL = Object.fromEntries(VISIT_TYPE_OPTIONS.map((o) => [o.value, o.label])) as Record<
  VisitType,
  string
>;

export const REFERRAL_SOURCE_OPTIONS: Array<{ value: ReferralSource; label: string }> = [
  { value: "SELF", label: "Self-referral" },
  { value: "CLINIC", label: "Clinic" },
  { value: "COMMUNITY_HEALTH_CENTRE", label: "Community health centre" },
  { value: "HOSPITAL", label: "Hospital" },
  { value: "HOME_BASED_CARE", label: "Home-based care" },
  { value: "PRIVATE_PRACTITIONER", label: "Private practitioner" },
  { value: "TRADITIONAL_HEALTH_PRACTITIONER", label: "Traditional health practitioner" },
  { value: "NGO", label: "Non-government organisation" },
  { value: "EMTCT", label: "EMTCT" },
  { value: "VCT", label: "VCT" },
  { value: "OTHER", label: "Other" },
];

export const FIRST_STOP_OPTIONS: Array<{ value: FirstStop; label: string; hint: string }> = [
  { value: "VITALS", label: "Vitals room", hint: "Vitals are taken first" },
  { value: "CONSULTATION", label: "Consultation", hint: "Straight to the consulting room" },
];

export const PATIENT_CATEGORY_LABEL: Record<PatientCategory, string> = {
  UNDER_5: "PHC headcount under 5 years",
  AGE_5_TO_9: "PHC headcount 5-9 years",
  AGE_10_TO_19: "PHC headcount 10-19 years",
  AGE_20_AND_OLDER: "PHC headcount 20 years and older",
};

// Patients' Visits: each status's name and badge colour.
export const VISIT_STATUS_OPTIONS: Array<{ value: VisitListStatus; label: string; tone: "neutral" | "info" | "progress" | "good" | "warn" | "bad" }> = [
  { value: "WAITING", label: "Waiting", tone: "neutral" },
  { value: "CALLED", label: "Called", tone: "info" },
  { value: "MISSED", label: "Missed call", tone: "warn" },
  { value: "VITALS_TAKEN", label: "Vitals taken", tone: "info" },
  { value: "IN_CONSULTATION", label: "In consultation", tone: "progress" },
  { value: "CONSULTED", label: "Consulted", tone: "progress" },
  { value: "PRESCRIBED", label: "Prescribed", tone: "progress" },
  { value: "PARTLY_DISPENSED", label: "Partly dispensed", tone: "warn" },
  { value: "DISPENSED", label: "Dispensed", tone: "good" },
  { value: "OUT_OF_STOCK", label: "Out of stock", tone: "bad" },
  { value: "COMPLETED", label: "Completed", tone: "good" },
  { value: "CANCELLED", label: "Cancelled", tone: "bad" },
];
