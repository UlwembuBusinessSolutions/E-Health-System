import type { Address, SupplierPayload, SupplierType, SupplierView } from "@/shared/api/pharmacySuppliers";

// The Add / Edit Supplier form (Tshwane's Supplier form) as the screen holds
// it — every field a string — and its rules, mirroring the server's
// SupplierRules so mistakes show before saving.

export type AddressForm = Record<keyof Address, string>;
export type AddressKind = "generalAddress" | "physicalAddress" | "paymentAddress";

export interface SupplierForm {
  facilityId: string;
  name: string;
  shortName: string;
  code: string;
  type: SupplierType | "";
  contactName: string;
  phone: string;
  email: string;
  fax: string;
  generalAddress: AddressForm;
  physicalAddress: AddressForm;
  paymentAddress: AddressForm;
  bankName: string;
  bankBranch: string;
  bankAccountNumber: string;
  bankAccountType: string;
  ediEnabled: boolean;
  notes: string;
  active: boolean;
}

/** Errors by field; address fields as "generalAddress.postalCode". */
export type SupplierErrors = Partial<Record<string, string>>;

export const ADDRESSES: Array<{ kind: AddressKind; title: string; streetLabel: string }> = [
  { kind: "generalAddress", title: "General / postal address", streetLabel: "Street / PO Box" },
  { kind: "physicalAddress", title: "Physical address", streetLabel: "Physical address" },
  { kind: "paymentAddress", title: "Payment address", streetLabel: "Payment address" },
];

export const ACCOUNT_TYPES = ["Cheque", "Savings", "Transmission", "Current"];

const blankAddress = (): AddressForm => ({ street: "", suburb: "", city: "", postalCode: "", country: "" });
const addressForm = (a: Address): AddressForm => ({
  street: a.street ?? "",
  suburb: a.suburb ?? "",
  city: a.city ?? "",
  postalCode: a.postalCode ?? "",
  country: a.country ?? "",
});

export function blankSupplierForm(facilityId = ""): SupplierForm {
  return {
    facilityId,
    name: "",
    shortName: "",
    code: "",
    type: "",
    contactName: "",
    phone: "",
    email: "",
    fax: "",
    generalAddress: blankAddress(),
    physicalAddress: blankAddress(),
    paymentAddress: blankAddress(),
    bankName: "",
    bankBranch: "",
    bankAccountNumber: "",
    bankAccountType: "",
    ediEnabled: false,
    notes: "",
    active: true,
  };
}

export function formFromSupplier(view: SupplierView): SupplierForm {
  const d = view.details;
  return {
    facilityId: d.facilityId ?? "",
    name: d.name,
    shortName: d.shortName ?? "",
    code: d.code ?? "",
    type: d.type ?? "",
    contactName: d.contactName ?? "",
    phone: d.phone ?? "",
    email: d.email ?? "",
    fax: d.fax ?? "",
    generalAddress: addressForm(d.generalAddress),
    physicalAddress: addressForm(d.physicalAddress),
    paymentAddress: addressForm(d.paymentAddress),
    bankName: d.bankName ?? "",
    bankBranch: d.bankBranch ?? "",
    bankAccountNumber: d.bankAccountNumber ?? "",
    bankAccountType: d.bankAccountType ?? "",
    ediEnabled: d.ediEnabled,
    notes: d.notes ?? "",
    active: view.status === "ACTIVE",
  };
}

const orNull = (value: string) => (value.trim() === "" ? null : value.trim());
const address = (a: AddressForm): Address => ({
  street: orNull(a.street),
  suburb: orNull(a.suburb),
  city: orNull(a.city),
  postalCode: orNull(a.postalCode),
  country: orNull(a.country),
});

export function toPayload(form: SupplierForm, options: { includeStatus: boolean; confirmDistinct?: boolean; version?: number }): SupplierPayload {
  return {
    facilityId: form.facilityId || null,
    name: form.name.trim(),
    shortName: orNull(form.shortName),
    code: orNull(form.code),
    type: form.type || null,
    contactName: orNull(form.contactName),
    phone: orNull(form.phone),
    email: orNull(form.email),
    fax: orNull(form.fax),
    generalAddress: address(form.generalAddress),
    physicalAddress: address(form.physicalAddress),
    paymentAddress: address(form.paymentAddress),
    bankName: orNull(form.bankName),
    bankBranch: orNull(form.bankBranch),
    bankAccountNumber: orNull(form.bankAccountNumber),
    bankAccountType: orNull(form.bankAccountType),
    ediEnabled: form.ediEnabled,
    notes: orNull(form.notes),
    ...(options.includeStatus ? { active: form.active } : {}),
    ...(options.confirmDistinct ? { confirmDistinct: true } : {}),
    ...(options.version === undefined ? {} : { version: options.version }),
  };
}

const DIGITS = /^[0-9]+$/;
const CODE = /^[A-Za-z0-9]+$/;
const EMAIL = /^[^@\s]+@[^@\s]+\.[^@\s]+$/;

/** Tshwane's required fields and formats. Keys match the form fields. */
export function validateSupplier(form: SupplierForm): SupplierErrors {
  const errors: SupplierErrors = {};
  const phone = form.phone.replace(/\s/g, "");
  if (!form.facilityId) errors.facilityId = "Choose the clinic this supplier belongs to.";
  if (!form.name.trim()) errors.name = "Enter the supplier name.";
  if (!form.code.trim()) errors.code = "Enter a supplier code.";
  else if (!CODE.test(form.code.trim())) errors.code = "Use letters and numbers only.";
  if (!form.contactName.trim()) errors.contactName = "Enter the main contact's name.";
  if (!phone) errors.phone = "Enter the phone number.";
  else if (!DIGITS.test(phone)) errors.phone = "Use digits only, e.g. 27210001234.";
  if (!form.email.trim()) errors.email = "Enter the supplier's email address.";
  else if (!EMAIL.test(form.email.trim())) errors.email = "Enter a valid email address.";
  if (form.bankBranch.trim().length > 20) errors.bankBranch = "At most 20 characters.";
  if (form.bankAccountNumber.trim() && !DIGITS.test(form.bankAccountNumber.trim())) {
    errors.bankAccountNumber = "Use digits only.";
  }
  for (const { kind } of ADDRESSES) {
    const code = form[kind].postalCode.trim();
    if (code && !DIGITS.test(code)) errors[`${kind}.postalCode`] = "Use digits only.";
  }
  return errors;
}

/** Which tab of the full form a field sits on, so a failed save can open it. */
export function tabOfError(field: string): "address" | "banking" | null {
  if (field.includes("Address.")) return "address";
  if (field.startsWith("bank")) return "banking";
  return null;
}

export const sameAddress = (a: AddressForm, b: AddressForm) =>
  (Object.keys(a) as Array<keyof AddressForm>).every((key) => a[key] === b[key]);

export function initials(name: string): string {
  return name
    .split(/\s+/)
    .filter((word) => /^[A-Za-z]/.test(word))
    .slice(0, 2)
    .map((word) => word[0].toUpperCase())
    .join("");
}
