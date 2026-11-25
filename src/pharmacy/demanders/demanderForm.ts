import type {
  Authority,
  DemanderDetails,
  DemanderType,
  DemanderView,
  RequisitionDay,
  RequisitionFrequency,
  UnitType,
} from "@/shared/api/pharmacyDemanders";

// Tshwane's Add / Edit Demander form as the screen holds it (numbers as
// strings while typed), its fixed choices in words, its steps, and its rules
// — mirroring the server's DemanderRules.

export const UNIT_TYPES: Array<{ value: UnitType; label: string; description: string }> = [
  { value: "WARD", label: "Ward", description: "Inpatient ward — requisitions from the pharmacy store. Has a bed count." },
  { value: "CLINIC", label: "Clinic / OPD", description: "Outpatient or specialist clinic (OPD, ARV, TB, maternal, EPI)." },
  { value: "ROOM", label: "Consultation room", description: "Doctor or nurse room with room stock, linked to procedure-based deductions." },
  { value: "SUB_PHARMACY", label: "Sub-pharmacy", description: "Satellite dispensary or sub-store with its own stock." },
];
export const unitTypeLabel = (value: UnitType) => UNIT_TYPES.find((t) => t.value === value)?.label ?? value;

export const DEMANDER_TYPES: Array<{ value: DemanderType; label: string }> = [
  { value: "REGIONAL_PHARMACY", label: "Regional pharmacy" },
  { value: "INTERNAL", label: "Internal" },
];
export const AUTHORITIES: Array<{ value: Authority; label: string }> = [
  { value: "LOCAL_AUTHORITY", label: "Local authority" },
  { value: "PROVINCIAL", label: "Provincial" },
  { value: "NATIONAL", label: "National" },
  { value: "PRIVATE", label: "Private" },
];
export const LEVELS = [1, 2, 3, 4].map((n) => ({ value: String(n), label: `Level ${n}` }));
export const FREQUENCIES: Array<{ value: RequisitionFrequency; label: string }> = [
  { value: "WEEKLY", label: "Weekly" },
  { value: "FORTNIGHTLY", label: "Fortnightly" },
  { value: "MONTHLY", label: "Monthly" },
  { value: "ON_DEMAND", label: "On demand" },
];
export const DAYS: Array<{ value: RequisitionDay; label: string }> = [
  { value: "MONDAY", label: "Monday" },
  { value: "TUESDAY", label: "Tuesday" },
  { value: "WEDNESDAY", label: "Wednesday" },
  { value: "THURSDAY", label: "Thursday" },
  { value: "FRIDAY", label: "Friday" },
];
export const labelOf = <T extends string>(options: Array<{ value: T; label: string }>, value: T | null) =>
  options.find((o) => o.value === value)?.label ?? "";

export const STEPS = [
  { id: "basic", label: "Basic info" },
  { id: "contact", label: "Contact & service" },
  { id: "costCentre", label: "Cost centre" },
  { id: "staff", label: "Staff & settings" },
  { id: "notes", label: "Notes" },
] as const;
export type StepId = (typeof STEPS)[number]["id"] | "items";

/** Whole-number fields, typed as text. */
export const COUNT_FIELDS = ["bedCount", "serviceBeds", "inPatients", "outPatients", "population", "pp", "lt"] as const;
type CountField = (typeof COUNT_FIELDS)[number];

export interface DemanderForm {
  facilityId: string;
  unitType: UnitType;
  name: string;
  description: string;
  type: DemanderType | "";
  accountNumber: string;
  authority: Authority | "";
  level: string;
  storeLocationId: string;
  dispensing: boolean;
  useMax: boolean;
  contactName: string;
  phone: string;
  fax: string;
  email: string;
  costCentreId: string;
  headUserId: string;
  ipRanges: string[];
  restrictItems: boolean;
  allowUrgent: boolean;
  requireAuthorisation: boolean;
  transfersBetween: boolean;
  roomStock: boolean;
  requisitionFrequency: RequisitionFrequency;
  requisitionDay: RequisitionDay;
  maxRequisitionValue: string;
  notes: string;
  counts: Record<CountField, string>;
}

export type DemanderErrors = Partial<Record<string, string>>;

const blankCounts = (): Record<CountField, string> =>
  Object.fromEntries(COUNT_FIELDS.map((f) => [f, ""])) as Record<CountField, string>;

/** Tshwane's defaults: a ward, the first three settings on, fortnightly on Tuesday, R50,000. */
export function blankDemanderForm(facilityId = ""): DemanderForm {
  return {
    facilityId,
    unitType: "WARD",
    name: "",
    description: "",
    type: "",
    accountNumber: "",
    authority: "",
    level: "",
    storeLocationId: "",
    dispensing: false,
    useMax: false,
    contactName: "",
    phone: "",
    fax: "",
    email: "",
    costCentreId: "",
    headUserId: "",
    ipRanges: [],
    restrictItems: true,
    allowUrgent: true,
    requireAuthorisation: true,
    transfersBetween: false,
    roomStock: false,
    requisitionFrequency: "FORTNIGHTLY",
    requisitionDay: "TUESDAY",
    maxRequisitionValue: "50000",
    notes: "",
    counts: blankCounts(),
  };
}

const str = (value: string | number | null) => (value === null ? "" : String(value));

export function formFromDemander(view: DemanderView): DemanderForm {
  const d = view.details;
  return {
    facilityId: d.facilityId ?? "",
    unitType: d.unitType,
    name: d.name,
    description: d.description ?? "",
    type: d.type ?? "",
    accountNumber: d.accountNumber ?? "",
    authority: d.authority ?? "",
    level: str(d.level),
    storeLocationId: d.storeLocationId ?? "",
    dispensing: d.dispensing,
    useMax: d.useMax,
    contactName: d.contactName ?? "",
    phone: d.phone ?? "",
    fax: d.fax ?? "",
    email: d.email ?? "",
    costCentreId: d.costCentreId ?? "",
    headUserId: d.headUserId ?? "",
    ipRanges: [...d.ipRanges],
    restrictItems: d.restrictItems,
    allowUrgent: d.allowUrgent,
    requireAuthorisation: d.requireAuthorisation,
    transfersBetween: d.transfersBetween,
    roomStock: d.roomStock,
    requisitionFrequency: d.requisitionFrequency,
    requisitionDay: d.requisitionDay,
    maxRequisitionValue: str(d.maxRequisitionValue),
    notes: d.notes ?? "",
    counts: Object.fromEntries(COUNT_FIELDS.map((f) => [f, str(d[f])])) as Record<CountField, string>,
  };
}

const orNull = (value: string) => (value.trim() === "" ? null : value.trim());
const int = (value: string) => (value.trim() === "" ? null : Number(value));

export function toPayload(form: DemanderForm): DemanderDetails {
  return {
    facilityId: form.facilityId || null,
    unitType: form.unitType,
    name: form.name.trim(),
    description: orNull(form.description),
    type: form.type || null,
    accountNumber: orNull(form.accountNumber),
    authority: form.authority || null,
    level: int(form.level),
    storeLocationId: form.storeLocationId || null,
    bedCount: form.unitType === "WARD" ? int(form.counts.bedCount) : null,
    dispensing: form.dispensing,
    useMax: form.useMax,
    contactName: orNull(form.contactName),
    phone: orNull(form.phone.replace(/\s/g, "")),
    fax: orNull(form.fax.replace(/\s/g, "")),
    email: orNull(form.email),
    serviceBeds: int(form.counts.serviceBeds),
    inPatients: int(form.counts.inPatients),
    outPatients: int(form.counts.outPatients),
    population: int(form.counts.population),
    pp: int(form.counts.pp),
    lt: int(form.counts.lt),
    costCentreId: form.costCentreId || null,
    headUserId: form.headUserId || null,
    ipRanges: form.ipRanges,
    restrictItems: form.restrictItems,
    allowUrgent: form.allowUrgent,
    requireAuthorisation: form.requireAuthorisation,
    transfersBetween: form.transfersBetween,
    roomStock: form.roomStock,
    requisitionFrequency: form.requisitionFrequency,
    requisitionDay: form.requisitionDay,
    maxRequisitionValue: form.maxRequisitionValue.trim() === "" ? 0 : Number(form.maxRequisitionValue),
    notes: orNull(form.notes),
  };
}

const DIGITS = /^[0-9]+$/;
const EMAIL = /^[^@\s]+@[^@\s]+\.[^@\s]+$/;
const IP = /^((25[0-5]|2[0-4][0-9]|1[0-9]{2}|[1-9]?[0-9])\.){3}(25[0-5]|2[0-4][0-9]|1[0-9]{2}|[1-9]?[0-9])(\/([0-9]|[12][0-9]|3[0-2]))?$/;

export const isIpRange = (value: string) => IP.test(value.trim());

/** Which step each field sits on, so a failed save opens the first step with a problem. */
export const STEP_OF: Record<string, StepId> = {
  facilityId: "basic", name: "basic", storeLocationId: "basic", bedCount: "basic", costCentreId: "costCentre",
  phone: "contact", fax: "contact", email: "contact", serviceBeds: "contact", inPatients: "contact",
  outPatients: "contact", population: "contact", pp: "contact", lt: "contact",
  maxRequisitionValue: "staff",
};

/**
 * Tshwane's rules: clinic, name and store required, and a cost centre where the clinic requires one;
 * phone 10–11 digits, fax up to 11 digits and email checked when given.
 */
export function validateDemander(form: DemanderForm, requiresCostCentre: boolean): DemanderErrors {
  const errors: DemanderErrors = {};
  if (!form.facilityId) errors.facilityId = "Please select a clinic.";
  if (!form.name.trim()) errors.name = "Demander name is required.";
  if (!form.storeLocationId) errors.storeLocationId = "Please select a store.";
  if (requiresCostCentre && !form.costCentreId) errors.costCentreId = "Please select a cost centre.";
  const phone = form.phone.replace(/\s/g, "");
  if (phone && (!DIGITS.test(phone) || phone.length < 10 || phone.length > 11)) errors.phone = "Enter a valid 10-digit phone number.";
  const fax = form.fax.replace(/\s/g, "");
  if (fax && (!DIGITS.test(fax) || fax.length > 11)) errors.fax = "Use up to 11 digits.";
  if (form.email.trim() && !EMAIL.test(form.email.trim())) errors.email = "Enter a valid email address.";
  for (const field of COUNT_FIELDS) {
    const value = form.counts[field].trim();
    if (value && !DIGITS.test(value)) errors[field] = "Whole numbers only.";
  }
  const max = form.maxRequisitionValue.trim();
  if (max && !/^\d+(\.\d{1,2})?$/.test(max)) errors.maxRequisitionValue = "Rand amount, e.g. 50000 (0 = no limit).";
  return errors;
}
