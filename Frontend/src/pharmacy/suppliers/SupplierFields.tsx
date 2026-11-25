import { useEffect, useId, useRef, useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { getFacilities } from "@/shared/api/facilities";
import { checkSupplierAvailability, SUPPLIER_TYPES } from "@/shared/api/pharmacySuppliers";
import { Input } from "@/shared/components/Input";
import { Select } from "@/shared/components/Select";
import { CheckField, ChoiceField, Section } from "@/pharmacy/components/formFields";
import { ACCOUNT_TYPES, ADDRESSES, sameAddress, type AddressForm, type AddressKind, type SupplierErrors, type SupplierForm } from "./supplierForm";

// The sections of Tshwane's Supplier form, shared by the Add / Edit page and
// the quick add while receiving stock.

export type SetSupplierField = <K extends keyof SupplierForm>(key: K, value: SupplierForm[K]) => void;

export interface FieldsProps {
  form: SupplierForm;
  set: SetSupplierField;
  errors: SupplierErrors;
}

/**
 * The live "already exists" check for the code and the email (Tshwane checks
 * when the field is left). `exceptId` is the supplier being edited.
 */
export function useAvailability(form: SupplierForm, exceptId?: string) {
  const [checked, setChecked] = useState({ code: "", email: "" });
  const [taken, setTaken] = useState({ code: false, email: false });
  const latest = useRef(0);

  useEffect(() => {
    if (!checked.code && !checked.email) return;
    const ticket = ++latest.current;
    checkSupplierAvailability(checked.code, checked.email, exceptId)
      .then((result) => {
        if (ticket === latest.current) setTaken({ code: result.codeTaken, email: result.emailTaken });
      })
      .catch(() => undefined); // the server checks again on save
  }, [checked, exceptId]);

  const codeChanged = form.code.trim().toLowerCase() !== checked.code.toLowerCase();
  const emailChanged = form.email.trim().toLowerCase() !== checked.email.toLowerCase();
  return {
    check: () => setChecked({ code: form.code.trim(), email: form.email.trim() }),
    codeTaken: taken.code && !codeChanged,
    emailTaken: taken.email && !emailChanged,
  };
}

export type Availability = ReturnType<typeof useAvailability>;

const digitsOnly = (value: string) => value.replace(/[^0-9 ]/g, "");

export function CompanySection({ form, set, errors, availability }: FieldsProps & { availability: Availability }) {
  const facilities = useQuery({ queryKey: ["facilities"], queryFn: getFacilities, staleTime: 5 * 60_000 });
  return (
    <Section title="Company information">
      <Select
        label="Clinic"
        required
        value={form.facilityId}
        onChange={(e) => set("facilityId", e.target.value)}
        options={(facilities.data ?? []).map((f) => ({ value: f.id, label: f.name }))}
        placeholder="Select clinic"
        error={errors.facilityId}
      />
      <Input label="Supplier name" required value={form.name} onChange={(e) => set("name", e.target.value)} placeholder="e.g. Depot Pharmaceuticals" maxLength={200} error={errors.name} autoComplete="off" />
      <Input label="Short name" value={form.shortName} onChange={(e) => set("shortName", e.target.value)} placeholder="e.g. DPHAR" maxLength={30} autoComplete="off" />
      <Input
        label="Supplier code"
        required
        value={form.code}
        onChange={(e) => set("code", e.target.value)}
        onBlur={availability.check}
        placeholder="Letters and/or numbers"
        maxLength={30}
        error={errors.code ?? (availability.codeTaken ? "Supplier code already exists. Please use a unique code." : undefined)}
        hint="Used in purchase order numbering — must be unique."
        autoComplete="off"
      />
      <ChoiceField label="Supplier type" value={form.type} options={SUPPLIER_TYPES} onChange={(v) => set("type", v)} wide />
    </Section>
  );
}

export function MainContactSection({ form, set, errors, availability }: FieldsProps & { availability: Availability }) {
  return (
    <Section title="Main contact">
      <Input label="Contact name" required value={form.contactName} onChange={(e) => set("contactName", e.target.value)} placeholder="Full name" maxLength={150} error={errors.contactName} autoComplete="off" />
      <Input label="Phone" required value={form.phone} onChange={(e) => set("phone", digitsOnly(e.target.value))} placeholder="e.g. 27210001234" inputMode="numeric" maxLength={30} error={errors.phone} autoComplete="off" />
      <Input
        label="Email"
        required
        type="email"
        value={form.email}
        onChange={(e) => set("email", e.target.value)}
        onBlur={availability.check}
        placeholder="orders@supplier.co.za"
        maxLength={200}
        error={errors.email ?? (availability.emailTaken ? "Supplier email already exists." : undefined)}
        autoComplete="off"
      />
      <Input label="Fax" value={form.fax} onChange={(e) => set("fax", e.target.value)} maxLength={30} autoComplete="off" />
    </Section>
  );
}

export function AddressSection({ form, set, errors }: FieldsProps) {
  const setAddress = (kind: AddressKind, field: keyof AddressForm, value: string) =>
    set(kind, { ...form[kind], [field]: value });
  // Tshwane's "Same as General Address": ticking copies the general address
  // into the physical one, unticking clears it.
  const same = sameAddress(form.generalAddress, form.physicalAddress) && form.generalAddress.street !== "";
  return (
    <div className="space-y-6">
      {ADDRESSES.map(({ kind, title, streetLabel }) => (
        <Section key={kind} title={title}>
          {kind === "physicalAddress" && (
            <div className="sm:col-span-2 lg:col-span-3">
              <CheckField
                label="Same as general address"
                checked={same}
                onChange={(on) => set("physicalAddress", on ? { ...form.generalAddress } : { street: "", suburb: "", city: "", postalCode: "", country: "" })}
              />
            </div>
          )}
          <div className="sm:col-span-2 lg:col-span-3">
            <Input label={streetLabel} value={form[kind].street} onChange={(e) => setAddress(kind, "street", e.target.value)} placeholder="Street address or PO Box" maxLength={300} autoComplete="off" />
          </div>
          <Input label="Suburb" value={form[kind].suburb} onChange={(e) => setAddress(kind, "suburb", e.target.value)} maxLength={100} autoComplete="off" />
          <Input label="City" value={form[kind].city} onChange={(e) => setAddress(kind, "city", e.target.value)} maxLength={100} autoComplete="off" />
          <Input label="Postal code" value={form[kind].postalCode} onChange={(e) => setAddress(kind, "postalCode", e.target.value.replace(/[^0-9]/g, ""))} inputMode="numeric" maxLength={10} error={errors[`${kind}.postalCode`]} autoComplete="off" />
          <Input label="Country" value={form[kind].country} onChange={(e) => setAddress(kind, "country", e.target.value)} placeholder="South Africa" maxLength={100} autoComplete="off" />
        </Section>
      ))}
    </div>
  );
}

export function BankingSection({ form, set, errors }: FieldsProps) {
  return (
    <Section title="Banking details">
      <Input label="Bank name" value={form.bankName} onChange={(e) => set("bankName", e.target.value)} placeholder="e.g. ABSA Bank" maxLength={100} autoComplete="off" />
      <Input label="Branch" value={form.bankBranch} onChange={(e) => set("bankBranch", e.target.value)} placeholder="Branch name or code" maxLength={20} error={errors.bankBranch} autoComplete="off" />
      <Input label="Account number" value={form.bankAccountNumber} onChange={(e) => set("bankAccountNumber", e.target.value.replace(/[^0-9]/g, ""))} inputMode="numeric" maxLength={30} error={errors.bankAccountNumber} autoComplete="off" />
      <Input label="Account type" value={form.bankAccountType} onChange={(e) => set("bankAccountType", e.target.value)} placeholder="e.g. Cheque / Savings" maxLength={50} list="supplier-account-types" autoComplete="off" />
      <datalist id="supplier-account-types">
        {ACCOUNT_TYPES.map((type) => <option key={type} value={type} />)}
      </datalist>
      <div className="sm:col-span-2">
        <CheckField label="Enable EDI" hint="Orders go to this supplier by electronic data interchange." checked={form.ediEnabled} onChange={(on) => set("ediEnabled", on)} />
      </div>
    </Section>
  );
}

export function NotesSection({ form, set }: FieldsProps) {
  const id = useId();
  return (
    <Section title="Notes / remarks">
      <div className="sm:col-span-2 lg:col-span-3">
        <div className="flex flex-col gap-1.5">
          <label htmlFor={id} className="text-[13px] font-medium text-text-primary">Notes</label>
          <textarea
            id={id}
            value={form.notes}
            onChange={(e) => set("notes", e.target.value)}
            rows={5}
            maxLength={2000}
            className="w-full rounded-lg border border-border-strong bg-surface-raised px-3.5 py-2.5 text-[14px] text-text-primary placeholder:text-text-tertiary focus:border-brand-500 focus:outline-none focus:ring-2 focus:ring-brand-400/40"
            placeholder="Delivery days, order cut-offs, anything the team should know"
          />
          <span className="text-right text-[12px] text-text-secondary">{form.notes.length} / 2000</span>
        </div>
      </div>
    </Section>
  );
}
