import { useId, useState } from "react";
import clsx from "clsx";
import { Network, Plus, X } from "lucide-react";
import type { DemanderOptions } from "@/shared/api/pharmacyDemanders";
import { Button } from "@/shared/components/Button";
import { Input } from "@/shared/components/Input";
import { Select } from "@/shared/components/Select";
import { CheckField, Section } from "@/pharmacy/components/formFields";
import { formatRand } from "@/pharmacy/catalogue/catalogueRules";
import { Link } from "react-router-dom";
import { CostCentreDialog } from "@/pharmacy/costCentres/CostCentreDialog";
import {
  AUTHORITIES,
  DAYS,
  DEMANDER_TYPES,
  FREQUENCIES,
  isIpRange,
  LEVELS,
  UNIT_TYPES,
  type COUNT_FIELDS,
  type DemanderErrors,
  type DemanderForm,
} from "./demanderForm";

// The steps of Tshwane's Add / Edit Demander form.

export type SetDemanderField = <K extends keyof DemanderForm>(key: K, value: DemanderForm[K]) => void;

export interface StepProps {
  form: DemanderForm;
  set: SetDemanderField;
  errors: DemanderErrors;
  options: DemanderOptions | undefined;
}

const digits = (value: string) => value.replace(/[^0-9]/g, "");

function CountInput({ form, set, errors, field, label, placeholder }: StepProps & { field: (typeof COUNT_FIELDS)[number]; label: string; placeholder?: string }) {
  return (
    <Input
      label={label}
      value={form.counts[field]}
      onChange={(e) => set("counts", { ...form.counts, [field]: digits(e.target.value) })}
      inputMode="numeric"
      maxLength={8}
      placeholder={placeholder}
      error={errors[field]}
      autoComplete="off"
    />
  );
}

export function BasicInfoStep(props: StepProps & { code: string | null; clinics: Array<{ id: string; name: string }> }) {
  const { form, set, errors, options, code, clinics } = props;
  return (
    <div className="space-y-6">
      <Section title="Clinic assignment">
        <Select
          label="Clinic"
          required
          value={form.facilityId}
          onChange={(e) => {
            // Stores, cost centres and staff belong to a clinic.
            set("facilityId", e.target.value);
            set("storeLocationId", "");
            set("costCentreId", "");
            set("headUserId", "");
          }}
          options={clinics.map((c) => ({ value: c.id, label: c.name }))}
          placeholder="— Select clinic —"
          error={errors.facilityId}
        />
      </Section>
      <section>
        <h3 className="text-[14px] font-semibold text-text-primary">Demander type</h3>
        <div role="radiogroup" aria-label="Demander type" className="mt-3 grid grid-cols-1 gap-3 sm:grid-cols-2 xl:grid-cols-4">
          {UNIT_TYPES.map((t) => {
            const selected = form.unitType === t.value;
            return (
              <button
                key={t.value}
                type="button"
                role="radio"
                aria-checked={selected}
                onClick={() => set("unitType", t.value)}
                className={clsx(
                  "rounded-lg border px-4 py-3 text-left transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-brand-400",
                  selected ? "border-brand-500 bg-surface-sunken" : "border-border-subtle hover:bg-surface-sunken",
                )}
              >
                <span className={clsx("block text-[14px] font-semibold", selected ? "text-text-accent" : "text-text-primary")}>{t.label}</span>
                <span className="mt-0.5 block text-[12.5px] text-text-secondary">{t.description}</span>
              </button>
            );
          })}
        </div>
      </section>
      <Section title="Basic details">
        <Input label="Code" value={code ?? ""} placeholder="Generated on save" readOnly disabled hint={code ? undefined : "Given automatically when you save."} />
        <Input label="Demander name" required value={form.name} onChange={(e) => set("name", e.target.value)} placeholder="e.g. Ward 3B, ARV Clinic, OPD Room 2" maxLength={200} error={errors.name} autoComplete="off" />
        <Input label="Description / purpose" value={form.description} onChange={(e) => set("description", e.target.value)} placeholder="Brief description of this unit" maxLength={300} autoComplete="off" />
        <Select label="Type" value={form.type} onChange={(e) => set("type", e.target.value as DemanderForm["type"])} options={DEMANDER_TYPES} placeholder="Select type" />
        <Input label="Account no." value={form.accountNumber} onChange={(e) => set("accountNumber", e.target.value)} placeholder="Account number" maxLength={50} autoComplete="off" />
        <Select label="Authority" value={form.authority} onChange={(e) => set("authority", e.target.value as DemanderForm["authority"])} options={AUTHORITIES} placeholder="Select authority" />
        <Select label="Level" value={form.level} onChange={(e) => set("level", e.target.value)} options={LEVELS} placeholder="Select level" />
        <Select
          label="Store"
          required
          value={form.storeLocationId}
          onChange={(e) => set("storeLocationId", e.target.value)}
          options={(options?.stores ?? []).map((s) => ({ value: s.id, label: s.name }))}
          placeholder={form.facilityId ? "Select store" : "Select a clinic first"}
          disabled={!form.facilityId}
          error={errors.storeLocationId}
          hint={form.facilityId && options && options.stores.length === 0 ? "This clinic has no store yet." : "The store this demander requisitions from."}
        />
        {form.unitType === "WARD" && <CountInput {...props} field="bedCount" label="Bed count" placeholder="e.g. 24" />}
        <div className="sm:col-span-2 lg:col-span-3 grid grid-cols-1 gap-3 sm:grid-cols-2">
          <CheckField label="Dispensing" hint="This unit dispenses to patients." checked={form.dispensing} onChange={(on) => set("dispensing", on)} />
          <CheckField label="Use max" hint="Requisitions top stock up to the max level." checked={form.useMax} onChange={(on) => set("useMax", on)} />
        </div>
      </Section>
    </div>
  );
}

export function ContactServiceStep(props: StepProps) {
  const { form, set, errors } = props;
  return (
    <div className="space-y-6">
      <Section title="Main contact details">
        <Input label="Contact name" value={form.contactName} onChange={(e) => set("contactName", e.target.value)} placeholder="Full name" maxLength={150} autoComplete="off" />
        <Input label="Phone" value={form.phone} onChange={(e) => set("phone", digits(e.target.value))} placeholder="e.g. 0123456789" inputMode="numeric" maxLength={11} error={errors.phone} autoComplete="off" />
        <Input label="Fax" value={form.fax} onChange={(e) => set("fax", digits(e.target.value))} placeholder="Fax number" inputMode="numeric" maxLength={11} error={errors.fax} autoComplete="off" />
        <Input label="Email" type="email" value={form.email} onChange={(e) => set("email", e.target.value)} placeholder="contact@example.com" maxLength={200} error={errors.email} autoComplete="off" />
      </Section>
      <Section title="Service details">
        <CountInput {...props} field="serviceBeds" label="Beds" placeholder="No. of beds" />
        <CountInput {...props} field="inPatients" label="In-patients" placeholder="In-patient count" />
        <CountInput {...props} field="outPatients" label="Out-patients" placeholder="Out-patient count" />
        <CountInput {...props} field="population" label="Est. population" placeholder="Estimated population" />
        <CountInput {...props} field="pp" label="PP" placeholder="PP value" />
        <CountInput {...props} field="lt" label="LT" placeholder="LT value" />
      </Section>
    </div>
  );
}

export function CostCentreStep({ form, set, errors, options }: StepProps) {
  const [adding, setAdding] = useState(false);
  const accounts = (options?.costCentres ?? []).filter((c) => c.active || c.id === form.costCentreId);
  const selected = accounts.find((c) => c.id === form.costCentreId);
  const required = options?.requiresCostCentre ?? true;
  return (
    <div className="space-y-5">
      <Section
        title="Cost centre & budget account"
        description={required
          ? "The clinic's account this demander's requisitions are charged to. This clinic requires one."
          : "The clinic's account this demander's requisitions are charged to. This clinic doesn't require one; it can be added later."}
      >
        <div className="sm:col-span-2">
          <Select
            label="Cost centre"
            required={required}
            value={form.costCentreId}
            onChange={(e) => set("costCentreId", e.target.value)}
            options={accounts.map((c) => ({ value: c.id, label: `${c.accountNumber} — ${c.name}` }))}
            placeholder={form.facilityId ? "— Select cost centre —" : "Select a clinic first"}
            disabled={!form.facilityId}
            error={errors.costCentreId}
            hint={form.facilityId && accounts.length === 0 ? "This clinic has no accounts yet — add one." : undefined}
          />
        </div>
        <div className="flex flex-wrap items-end gap-3">
          <Button variant="secondary" icon={<Plus className="size-4" aria-hidden />} disabled={!form.facilityId} onClick={() => setAdding(true)}>
            Add account
          </Button>
          <Link to="/app/pharmacy/cost-centres" className="pb-2.5 text-[13px] font-medium text-text-accent hover:underline">
            Manage accounts
          </Link>
        </div>
      </Section>
      {selected && (
        <dl className="grid grid-cols-2 gap-x-8 gap-y-3 rounded-lg border border-border-subtle p-4 sm:grid-cols-3" aria-label="Account details">
          <Info label="Account no." value={selected.accountNumber} />
          <Info label="Account name" value={selected.name} />
          <Info label="Type" value={selected.accountType} />
          <Info label="Financial year" value={selected.financialYear} />
          <Info label="Annual budget" value={selected.annualBudget === null ? null : formatRand(selected.annualBudget)} />
          <Info label="Sub programme" value={selected.subProgramme} />
        </dl>
      )}
      {adding && (
        <CostCentreDialog
          facilityId={form.facilityId}
          onClose={() => setAdding(false)}
          onSaved={(account) => {
            set("costCentreId", account.id);
            setAdding(false);
          }}
        />
      )}
    </div>
  );
}

export function StaffSettingsStep(props: StepProps) {
  const { form, set, errors, options } = props;
  const ipId = useId();
  const [ip, setIp] = useState("");
  const [ipError, setIpError] = useState<string | null>(null);
  const head = options?.staff.find((s) => s.id === form.headUserId);

  function addIp() {
    const value = ip.trim();
    if (!value) return;
    if (!isIpRange(value)) return setIpError("Use an address or range, e.g. 192.168.1.20 or 192.168.1.0/24.");
    if (form.ipRanges.includes(value)) return setIpError("That range is already added.");
    set("ipRanges", [...form.ipRanges, value]);
    setIp("");
    setIpError(null);
  }

  return (
    <div className="space-y-6">
      <Section title="Head of unit">
        <Select
          label="Head of unit"
          value={form.headUserId}
          onChange={(e) => set("headUserId", e.target.value)}
          options={(options?.staff ?? []).map((s) => ({ value: s.id, label: s.name }))}
          placeholder={form.facilityId ? "— Select staff member —" : "Select a clinic first"}
          disabled={!form.facilityId}
        />
        <Input label="Head role" value={head?.role ?? ""} readOnly disabled placeholder="Filled in from the staff member" />
        <Input label="No. of staff" value={String(options?.staff.length ?? 0)} readOnly disabled hint="Active staff at this clinic." />
      </Section>
      <section>
        <h3 className="text-[14px] font-semibold text-text-primary">IP ranges for choosing this demander automatically</h3>
        <p className="mt-0.5 text-[13px] text-text-secondary">
          When a doctor signs in from one of these addresses, this demander is chosen for them. Enter an address or a range (CIDR), e.g. 192.168.1.0/24.
        </p>
        <div className="mt-3 flex max-w-xl items-end gap-2">
          <div className="flex-1">
            <label htmlFor={ipId} className="mb-1.5 block text-[13px] font-medium text-text-primary">Add IP range / address</label>
            <input
              id={ipId}
              value={ip}
              onChange={(e) => { setIp(e.target.value); setIpError(null); }}
              onKeyDown={(e) => { if (e.key === "Enter") { e.preventDefault(); addIp(); } }}
              placeholder="e.g. 192.168.1.0/24"
              className="h-11 w-full rounded-lg border border-border-strong bg-surface-raised px-3.5 text-[14px] text-text-primary focus:border-brand-500 focus:outline-none focus:ring-2 focus:ring-brand-400/40"
              aria-invalid={!!ipError}
            />
          </div>
          <Button variant="secondary" onClick={addIp}>Add</Button>
        </div>
        {ipError && <p role="alert" className="mt-1.5 text-[13px] text-danger-500">{ipError}</p>}
        <div className="mt-3 flex flex-wrap gap-2" aria-label="IP ranges">
          {form.ipRanges.length === 0 ? (
            <span className="text-[12.5px] text-text-secondary">No IP ranges added.</span>
          ) : (
            form.ipRanges.map((range) => (
              <span key={range} className="inline-flex items-center gap-1.5 rounded-full border border-border-subtle bg-surface-sunken py-1 pl-3 pr-1.5 font-mono text-[12.5px] text-text-primary">
                <Network className="size-3.5 text-text-secondary" aria-hidden />
                {range}
                <button type="button" onClick={() => set("ipRanges", form.ipRanges.filter((r) => r !== range))} className="grid size-5 place-items-center rounded-full hover:bg-surface-raised" aria-label={`Remove ${range}`}>
                  <X className="size-3" aria-hidden />
                </button>
              </span>
            ))
          )}
        </div>
      </section>
      <Section title="Requisition & stock settings">
        <div className="sm:col-span-2 lg:col-span-3 grid grid-cols-1 gap-3 lg:grid-cols-2">
          <CheckField label="Restrict to authorised items only" hint="The demander can only requisition items on its approved list." checked={form.restrictItems} onChange={(on) => set("restrictItems", on)} />
          <CheckField label="Allow urgent / emergency requisitions" hint="Requisitions from this demander can be marked URGENT." checked={form.allowUrgent} onChange={(on) => set("allowUrgent", on)} />
          <CheckField label="Require pharmacist authorisation" hint="Every requisition needs a pharmacist's approval before posting." checked={form.requireAuthorisation} onChange={(on) => set("requireAuthorisation", on)} />
          <CheckField label="Enable demander-to-demander transfers" hint="This unit can receive stock from other demanders." checked={form.transfersBetween} onChange={(on) => set("transfersBetween", on)} />
          <CheckField label="Enable room stock (procedure-linked deductions)" hint="Linked items are deducted when a procedure is recorded." checked={form.roomStock} onChange={(on) => set("roomStock", on)} />
        </div>
        <Select label="Requisition frequency" value={form.requisitionFrequency} onChange={(e) => set("requisitionFrequency", e.target.value as DemanderForm["requisitionFrequency"])} options={FREQUENCIES} />
        <Select label="Requisition day" value={form.requisitionDay} onChange={(e) => set("requisitionDay", e.target.value as DemanderForm["requisitionDay"])} options={DAYS} />
        <Input
          label="Max requisition value"
          value={form.maxRequisitionValue}
          onChange={(e) => set("maxRequisitionValue", e.target.value.replace(/[^0-9.]/g, ""))}
          inputMode="decimal"
          icon={<span className="text-[14px] font-medium text-text-secondary">R</span>}
          hint="Amounts above this need DD authorisation. 0 = no limit."
          error={errors.maxRequisitionValue}
          autoComplete="off"
        />
      </Section>
    </div>
  );
}

export function NotesStep({ form, set }: StepProps) {
  const id = useId();
  return (
    <Section title="Notes">
      <div className="sm:col-span-2 lg:col-span-3 flex flex-col gap-1.5">
        <label htmlFor={id} className="text-[13px] font-medium text-text-primary">Notes</label>
        <textarea
          id={id}
          value={form.notes}
          onChange={(e) => set("notes", e.target.value)}
          rows={6}
          maxLength={2000}
          className="w-full rounded-lg border border-border-strong bg-surface-raised px-3.5 py-2.5 text-[14px] text-text-primary focus:border-brand-500 focus:outline-none focus:ring-2 focus:ring-brand-400/40"
          placeholder="Visible to pharmacy staff when processing requisitions"
        />
        <span className="text-[12.5px] text-text-secondary">These notes are shown to pharmacy staff when they process this demander's requisitions.</span>
      </div>
    </Section>
  );
}

export function Info({ label, value }: { label: string; value: string | null | undefined }) {
  return (
    <div className="min-w-0">
      <dt className="text-[12.5px] text-text-secondary">{label}</dt>
      <dd className="mt-0.5 break-words text-[14px] text-text-primary">{value || "—"}</dd>
    </div>
  );
}
