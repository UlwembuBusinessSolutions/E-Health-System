import { useEffect, useMemo, useState } from "react";
import { Link, useSearchParams } from "react-router-dom";
import { keepPreviousData, useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import clsx from "clsx";
import { AlertTriangle, BadgeCheck, CheckCircle2, Pill, Printer, Search, Send, ShieldAlert, Tag, Trash2, X } from "lucide-react";
import { ApiError } from "@/shared/api/client";
import { MIN_DIAGNOSIS_SEARCH_LENGTH, searchDiagnoses } from "@/shared/api/diagnoses";
import { searchMedicines } from "@/shared/api/prescribing";
import {
  addPatientAllergy,
  confirmNoKnownAllergies,
  generatePrescription,
  getPrescriptionContext,
  getPrescriptionOptions,
  prescriptionContextKey,
  rands,
  removePatientAllergy,
  searchAllergies,
  type DiagnosisRef,
  type Frequency,
  type Generated,
  type MedicineOption,
  type PrescriptionContext,
} from "@/shared/api/generatePrescription";
import { printPrescription } from "@/shared/lib/printPrescription";
import { EMPTY_FOLLOW_UP, FollowUpCard, type FollowUpDraft } from "./FollowUpCard";
import { Button } from "@/shared/components/Button";
import { Card } from "@/shared/components/Card";
import { PageHeader } from "@/shared/components/PageHeader";
import { MedicineLabel, printLabels } from "./MedicineLabel";

// Patient Care -> Consultation -> Generate prescription (City of Tshwane's
// Generate Prescription, Docs/generate-prescription-study.md). The diagnoses
// bring their guideline medicines; the patient's allergies are checked
// against every medicine; a medicine that clashes with an allergy, or isn't
// in the guideline for the chosen diagnoses, needs a reason. Prescribe sends
// the prescription to the pharmacy that dispenses for the clinic, where
// Pharmacy -> Dispensing hands it over.

interface Row {
  productId: string;
  dose: string;
  frequency: string;
  durationDays: string;
  route: string;
  instructions: string;
  quantity: string;
  quantityTouched: boolean;
  repeats: string;
  note: string;
  overrideReason: string;
  showLabel: boolean;
}

const errorText = (e: unknown, fallback: string) => (e instanceof ApiError ? e.message : fallback);

// Units a course needs, and the packs that hold them.
export function courseNeeds(row: Pick<Row, "dose" | "frequency" | "durationDays">, frequencies: Frequency[], option?: MedicineOption) {
  const dose = Number(row.dose.replace(",", "."));
  const f = frequencies.find((x) => x.code === row.frequency);
  const days = Number(row.durationDays);
  if (!option || !f || !Number.isFinite(dose) || dose <= 0) return null;
  const units = f.perDay == null ? dose : dose * f.perDay * (Number.isFinite(days) && days > 0 ? days : 0);
  if (units <= 0) return null;
  const sealed = option.baseUnit === "SEALED_PACK";
  const contents = option.packContents && option.packContents > 0 ? option.packContents : null;
  const quantity = sealed ? (contents ? Math.ceil(units / contents) : 1) : Math.ceil(units);
  return { units: Math.round(units * 100) / 100, quantity };
}

function directionsText(row: Row, frequencies: Frequency[], option: MedicineOption) {
  const f = frequencies.find((x) => x.code === row.frequency);
  const unit = option.doseUnit === "mL" || row.dose.trim() === "1" ? option.doseUnit : `${option.doseUnit}s`;
  if (!f || !row.dose) return "Directions not complete";
  const days = f.perDay != null && row.durationDays ? ` for ${row.durationDays} day${row.durationDays === "1" ? "" : "s"}` : "";
  return `${row.dose} ${unit} ${f.label}${days}${row.route ? ` (${row.route})` : ""}`;
}

export function GeneratePrescriptionPage() {
  const [params] = useSearchParams();
  const visitId = params.get("visitId") ?? "";
  const context = useQuery({ queryKey: prescriptionContextKey(visitId), queryFn: () => getPrescriptionContext(visitId), enabled: !!visitId });

  if (!visitId) return <Card className="p-6 text-[14px] text-text-secondary">Open Generate prescription from a visit&apos;s Consultation tab.</Card>;
  if (context.isLoading) return <Card className="p-6 text-[14px] text-text-secondary">Loading the visit…</Card>;
  if (context.isError || !context.data) {
    return <Card className="p-6 text-[14px] text-critical-600">{errorText(context.error, "The visit couldn't be loaded.")}</Card>;
  }
  return <Workspace key={visitId} ctx={context.data} />;
}

function Workspace({ ctx }: { ctx: PrescriptionContext }) {
  const queryClient = useQueryClient();
  const [diagnoses, setDiagnoses] = useState<DiagnosisRef[]>(ctx.diagnoses);
  const [rows, setRows] = useState<Row[]>([]);
  const [notes, setNotes] = useState("");
  const [followUp, setFollowUp] = useState<FollowUpDraft>(EMPTY_FOLLOW_UP);
  const [confirmed, setConfirmed] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [done, setDone] = useState<Generated | null>(null);
  const allergies = ctx.allergies;

  const diagnosisIds = diagnoses.map((d) => d.id);
  const rowIds = rows.map((r) => r.productId);
  const options = useQuery({
    queryKey: ["prescription-options", ctx.visitId, diagnosisIds.join(","), rowIds.join(","), allergies.allergies.map((a) => a.id).join(",")],
    queryFn: () => getPrescriptionOptions(ctx.visitId, diagnosisIds, rowIds),
    placeholderData: keepPreviousData,
  });
  const option = (id: string) => options.data?.products[id];

  const addRow = (productId: string) =>
    setRows((all) =>
      all.some((r) => r.productId === productId)
        ? all
        : [
            ...all,
            {
              productId,
              dose: "1",
              frequency: "",
              durationDays: "",
              route: "",
              instructions: "",
              quantity: "",
              quantityTouched: false,
              repeats: "0",
              note: "",
              overrideReason: "",
              showLabel: false,
            },
          ],
    );
  const updateRow = (productId: string, change: Partial<Row>) =>
    setRows((all) =>
      all.map((r) => {
        if (r.productId !== productId) return r;
        const next = { ...r, ...change };
        if (!next.quantityTouched && !("quantity" in change)) {
          const needs = courseNeeds(next, ctx.frequencies, option(productId));
          next.quantity = needs ? String(needs.quantity) : next.quantity;
        }
        return next;
      }),
    );

  const totals = useMemo(() => {
    let cost = 0;
    let quantity = 0;
    for (const r of rows) {
      const q = Number(r.quantity) || 0;
      quantity += q;
      cost += q * (option(r.productId)?.unitPrice ?? 0);
    }
    return { cost, quantity };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [rows, options.data]);

  const prescribe = useMutation({
    mutationFn: () =>
      generatePrescription(ctx.visitId, {
        diagnosisIds,
        notes: notes.trim() || null,
        followUp: followUp.date
          ? { date: followUp.date, time: followUp.time, reason: followUp.reason, assignedStaffId: followUp.staffId || null, notes: followUp.notes.trim() || null }
          : null,
        items: rows.map((r) => ({
          productId: r.productId,
          dose: r.dose.trim(),
          frequency: r.frequency,
          durationDays: r.durationDays ? Number(r.durationDays) : null,
          route: r.route || null,
          instructions: r.instructions.trim() || null,
          quantity: Number(r.quantity) || 0,
          repeats: Number(r.repeats) || 0,
          note: r.note.trim() || null,
          overrideReason: r.overrideReason.trim() || null,
        })),
      }),
    onSuccess: (g) => {
      setDone(g);
      setError(null);
      void queryClient.invalidateQueries({ queryKey: prescriptionContextKey(ctx.visitId) });
      window.scrollTo({ top: 0, behavior: "smooth" });
    },
    onError: (e) => setError(errorText(e, "The prescription wasn't created. Check the connection and try again.")),
  });

  const blockers: string[] = [];
  if (!ctx.prescriber.canPrescribe) blockers.push("You need a current HPCSA or SANC registration on your staff record to prescribe.");
  if (allergies.status === "UNKNOWN") blockers.push("Record the patient's allergies, or that they have none known.");
  if (diagnoses.length === 0) blockers.push("Add the diagnosis the medicines are for.");
  if (rows.length === 0) blockers.push("Choose at least one medicine.");
  for (const r of rows) {
    const o = option(r.productId);
    if (!o) continue;
    if (!r.frequency || !r.dose || !(Number(r.quantity) > 0)) blockers.push(`${o.name}: complete the dose, how often and the quantity.`);
    const needsReason = o.allergyClashes.length > 0 || o.guidelineFor.length === 0;
    if (needsReason && !r.overrideReason.trim()) blockers.push(`${o.name}: give your reason (see the warning).`);
  }
  if (followUp.date && !followUp.time) blockers.push("Follow-up: select an appointment slot, or choose no follow-up.");
  if (!confirmed) blockers.push("Confirm you have checked the patient's history.");

  if (done) {
    return (
      <div className="mx-auto flex w-full max-w-5xl flex-col gap-5">
        <PageHeader title="Prescription sent" description={`${ctx.patient.name} · ${ctx.visitNumber}`} />
        <Card className="p-6">
          <div className="flex items-start gap-3">
            <CheckCircle2 className="mt-0.5 size-6 shrink-0 text-success-600" aria-hidden />
            <div>
              <p className="text-[16px] font-semibold text-text-primary">
                {done.serialNumber} sent to {done.pharmacyName}
              </p>
              <p className="mt-1 text-[13.5px] text-text-secondary">
                {done.items} medicine{done.items === 1 ? "" : "s"} · {done.totalQuantity} to issue · {rands(done.totalCost)}
                {done.pharmacyTicket ? ` · pharmacy ticket ${done.pharmacyTicket}` : ""}. The patient collects it at the pharmacy; it is on
                Pharmacy → Dispensing.
              </p>
              <p className="mt-1 text-[13.5px] text-text-primary">
                Follow-up:{" "}
                {done.followUp
                  ? `${done.followUp.date} at ${done.followUp.time.slice(0, 5)} · ${done.followUp.reason ?? ""} · ${done.followUp.clinicName ?? ""}${done.followUp.withName ? ` with ${done.followUp.withName}` : ""}`
                  : "none booked"}
              </p>
            </div>
          </div>
          <div className="mt-5 flex flex-wrap gap-2">
            <Button onClick={() => printPrescription(done.prescriptionId)}>
              <Printer className="size-4" aria-hidden /> Print prescription
            </Button>
            <Button variant="secondary" onClick={() => printLabels(done.prescriptionId)}>
              <Tag className="size-4" aria-hidden /> Print medicine labels
            </Button>
            <Link to={`/app/clinical/patient-care?visitId=${ctx.visitId}&tab=consultation`} className="inline-flex">
              <Button variant="ghost">Back to the consultation</Button>
            </Link>
            <Link to={`/app/patients/${ctx.patient.id}?tab=medication`} className="inline-flex">
              <Button variant="ghost">Patient&apos;s medication</Button>
            </Link>
          </div>
        </Card>
      </div>
    );
  }

  return (
    <div className="mx-auto flex w-full max-w-6xl flex-col gap-5">
      <PageHeader title="Generate prescription" description="Choose the diagnoses and allergies, then the medicines. It goes to the pharmacy for the patient to collect." />
      <HeaderCard ctx={ctx} />

      {ctx.prescriptions.length > 0 && (
        <Card className="p-4">
          <p className="text-[13px] font-semibold text-text-primary">Already prescribed</p>
          {ctx.prescriptions.filter((p) => p.status === "RETURNED").map((p) => (
            <p key={`r-${p.id}`} role="alert" className="mt-2 rounded-lg border border-critical-500/40 bg-critical-50 px-3 py-2 text-[13px] text-critical-600">
              The pharmacy returned {p.serialNumber}: {p.returnNote}. Write a new prescription below.
            </p>
          ))}
          <ul className="mt-2 flex flex-wrap gap-2">
            {ctx.prescriptions.map((p) => (
              <li key={p.id} className="inline-flex items-center gap-2 rounded-lg border border-border-subtle px-3 py-1.5 text-[13px]">
                <span className="font-mono">{p.serialNumber}</span>
                <span className="text-text-secondary">{p.status.replace(/_/g, " ").toLowerCase()} · {p.items} item{p.items === 1 ? "" : "s"}</span>
                <button type="button" aria-label={`Print ${p.serialNumber}`} onClick={() => printPrescription(p.id)} className="rounded p-1 text-text-secondary hover:bg-surface-sunken">
                  <Printer className="size-3.5" aria-hidden />
                </button>
              </li>
            ))}
          </ul>
        </Card>
      )}

      <div className="grid gap-5 lg:grid-cols-2">
        <DiagnosesCard diagnoses={diagnoses} setDiagnoses={setDiagnoses} />
        <AllergiesCard ctx={ctx} />
      </div>

      <GuidelineCard
        byDiagnosis={options.data?.byDiagnosis ?? []}
        products={options.data?.products ?? {}}
        chosen={rowIds}
        onToggle={(id) => (rowIds.includes(id) ? setRows((all) => all.filter((r) => r.productId !== id)) : addRow(id))}
        loading={options.isFetching && !options.data}
      />

      <FollowUpCard clinicId={ctx.clinic.id} value={followUp} onChange={setFollowUp} />

      <Card className="p-5">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <h2 className="text-[15px] font-semibold text-text-primary">Medicines to prescribe</h2>
          <span className="text-[12.5px] text-text-secondary">Stock at {ctx.dispensingPharmacy.name}</span>
        </div>
        <AddMedicine visitId={ctx.visitId} onPick={addRow} />
        {rows.length === 0 ? (
          <p className="mt-4 rounded-xl border border-dashed border-border-strong p-5 text-center text-[13.5px] text-text-secondary">
            Tick guideline medicines above, or search for another medicine.
          </p>
        ) : (
          <ul className="mt-4 flex flex-col gap-3">
            {rows.map((r) => (
              <MedicineRow
                key={r.productId}
                row={r}
                option={option(r.productId)}
                ctx={ctx}
                onChange={(change) => updateRow(r.productId, change)}
                onRemove={() => setRows((all) => all.filter((x) => x.productId !== r.productId))}
              />
            ))}
          </ul>
        )}
      </Card>

      <Card className="p-5">
        <label htmlFor="rx-notes" className="text-[14px] font-semibold text-text-primary">
          Notes for the pharmacy
        </label>
        <textarea
          id="rx-notes"
          rows={3}
          maxLength={2000}
          value={notes}
          onChange={(e) => setNotes(e.target.value)}
          placeholder="Anything the pharmacist should know (optional)"
          className="mt-1.5 w-full rounded-lg border border-border-strong bg-surface-raised px-3 py-2 text-[14px] text-text-primary outline-none focus:border-brand-400 focus:ring-2 focus:ring-brand-100"
        />
      </Card>

      <Card className="sticky bottom-3 z-10 p-4 shadow-lg">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div className="flex flex-wrap gap-x-6 gap-y-1 text-[14px] text-text-primary">
            <span>
              Items: <strong>{rows.length}</strong>
            </span>
            <span>
              Quantity to issue: <strong>{totals.quantity}</strong>
            </span>
            <span>
              Total: <strong>{rands(totals.cost)}</strong>
            </span>
          </div>
          <Button loading={prescribe.isPending} disabled={blockers.length > 0} onClick={() => prescribe.mutate()}>
            <Send className="size-4" aria-hidden /> Prescribe and send to pharmacy
          </Button>
        </div>
        <label className="mt-3 flex items-start gap-2 text-[13px] text-text-primary">
          <input type="checkbox" checked={confirmed} onChange={(e) => setConfirmed(e.target.checked)} className="mt-0.5 size-4 accent-brand-500" />
          I have checked the patient&apos;s history and allergies, and these medicines serve the patient&apos;s need.
        </label>
        {error && (
          <p role="alert" className="mt-3 rounded-lg border border-critical-500/40 bg-critical-50 px-3 py-2 text-[13px] text-critical-600">
            {error}
          </p>
        )}
        {blockers.length > 0 && rows.length > 0 && (
          <ul className="mt-2 list-disc pl-5 text-[12.5px] text-text-secondary">
            {blockers.slice(0, 4).map((b) => (
              <li key={b}>{b}</li>
            ))}
          </ul>
        )}
      </Card>
    </div>
  );
}

function HeaderCard({ ctx }: { ctx: PrescriptionContext }) {
  const v = ctx.vitals;
  return (
    <Card className="grid gap-4 p-5 md:grid-cols-2">
      <div>
        <p className="text-[16px] font-semibold text-text-primary">{ctx.patient.name}</p>
        <dl className="mt-1 grid grid-cols-[auto_1fr] gap-x-3 gap-y-0.5 text-[13px]">
          <dt className="text-text-secondary">MPI</dt>
          <dd className="font-mono">{ctx.patient.mpiNumber}</dd>
          {ctx.patient.idNumber && (
            <>
              <dt className="text-text-secondary">ID number</dt>
              <dd className="font-mono">{ctx.patient.idNumber}</dd>
            </>
          )}
          <dt className="text-text-secondary">Sex / age</dt>
          <dd>
            {ctx.patient.sex ? ctx.patient.sex.charAt(0) + ctx.patient.sex.slice(1).toLowerCase() : "—"} · {ctx.patient.age}
          </dd>
          <dt className="text-text-secondary">Visit</dt>
          <dd>
            <span className="font-mono">{ctx.visitNumber}</span> · {ctx.visitDate}
          </dd>
        </dl>
      </div>
      <div>
        <p className="text-[13px] font-semibold uppercase tracking-wide text-text-secondary">Prescription detail</p>
        <dl className="mt-1 grid grid-cols-[auto_1fr] gap-x-3 gap-y-0.5 text-[13px]">
          <dt className="text-text-secondary">Prescriber</dt>
          <dd>
            {ctx.prescriber.name}
            {ctx.prescriber.registration && <span className="ml-1 font-mono text-[12px] text-text-secondary">{ctx.prescriber.registration}</span>}
          </dd>
          <dt className="text-text-secondary">Clinic</dt>
          <dd>{ctx.clinic.name}</dd>
          {(ctx.clinic.phone || ctx.clinic.address) && (
            <>
              <dt className="text-text-secondary">Contact</dt>
              <dd>{[ctx.clinic.phone, ctx.clinic.address].filter(Boolean).join(" · ")}</dd>
            </>
          )}
          <dt className="text-text-secondary">Dispensed at</dt>
          <dd>{ctx.dispensingPharmacy.name}</dd>
        </dl>
      </div>
      <div className="flex flex-wrap gap-2 md:col-span-2">
        {!ctx.prescriber.canPrescribe && (
          <span className="inline-flex items-center gap-1.5 rounded-lg bg-critical-50 px-2.5 py-1 text-[12.5px] font-medium text-critical-600">
            <AlertTriangle className="size-3.5" aria-hidden /> You can&apos;t prescribe: no current HPCSA or SANC registration on your staff record.
          </span>
        )}
        {v ? (
          <>
            {v.bloodPressure && <Vital label="BP" value={`${v.bloodPressure} mmHg`} />}
            {v.pulse != null && <Vital label="Pulse" value={`${v.pulse}/min`} />}
            {v.temperature != null && <Vital label="Temp." value={`${v.temperature} °C`} />}
            {v.spo2 != null && <Vital label="SpO2" value={`${v.spo2}%`} />}
            {v.weightKg != null && <Vital label="Weight" value={`${v.weightKg} kg`} />}
            {v.glucose != null && <Vital label="Glucose" value={`${v.glucose} mmol/L`} />}
          </>
        ) : (
          <span className="text-[12.5px] text-text-secondary">No vital signs taken on this visit.</span>
        )}
      </div>
    </Card>
  );
}

function Vital({ label, value }: { label: string; value: string }) {
  return (
    <span className="inline-flex items-center gap-1.5 rounded-lg bg-surface-sunken px-2.5 py-1 text-[12.5px]">
      <span className="text-text-secondary">{label}</span>
      <span className="font-semibold text-text-primary">{value}</span>
    </span>
  );
}

function useDebounced(value: string, ms = 250) {
  const [debounced, setDebounced] = useState(value);
  useEffect(() => {
    const t = setTimeout(() => setDebounced(value), ms);
    return () => clearTimeout(t);
  }, [value, ms]);
  return debounced;
}

function SearchInput({ id, label, value, onChange, placeholder }: { id: string; label: string; value: string; onChange: (v: string) => void; placeholder: string }) {
  return (
    <div className="relative mt-2">
      <label htmlFor={id} className="sr-only">
        {label}
      </label>
      <Search className="pointer-events-none absolute left-3 top-1/2 size-4 -translate-y-1/2 text-text-secondary" aria-hidden />
      <input
        id={id}
        type="search"
        autoComplete="off"
        value={value}
        onChange={(e) => onChange(e.target.value)}
        placeholder={placeholder}
        className="h-10 w-full rounded-lg border border-border-strong bg-surface-raised pl-9 pr-3 text-[14px] text-text-primary outline-none focus:border-brand-400 focus:ring-2 focus:ring-brand-100"
      />
    </div>
  );
}

function DiagnosesCard({ diagnoses, setDiagnoses }: { diagnoses: DiagnosisRef[]; setDiagnoses: (d: DiagnosisRef[]) => void }) {
  const [q, setQ] = useState("");
  const term = useDebounced(q.trim());
  const results = useQuery({ queryKey: ["diagnosis-search", term], queryFn: () => searchDiagnoses(term), enabled: term.length >= MIN_DIAGNOSIS_SEARCH_LENGTH });
  return (
    <Card className="p-5">
      <h2 className="text-[15px] font-semibold text-text-primary">Diagnosis</h2>
      <p className="mt-0.5 text-[12.5px] text-text-secondary">Each diagnosis brings the medicines linked to it in the treatment guideline.</p>
      <ul className="mt-3 flex flex-wrap gap-2">
        {diagnoses.length === 0 && <li className="text-[13px] text-text-secondary">None yet.</li>}
        {diagnoses.map((d) => (
          <li key={d.id} className="inline-flex items-center gap-1.5 rounded-full bg-[#1c2430] py-1 pl-3 pr-1.5 text-[12.5px] font-medium text-white">
            {d.code && <span className="font-mono opacity-80">{d.code}</span>}
            {d.name}
            <button type="button" aria-label={`Remove ${d.name}`} onClick={() => setDiagnoses(diagnoses.filter((x) => x.id !== d.id))} className="rounded-full p-0.5 hover:bg-white/20">
              <X className="size-3.5" aria-hidden />
            </button>
          </li>
        ))}
      </ul>
      <SearchInput id="rx-diagnosis-search" label="Add a diagnosis" value={q} onChange={setQ} placeholder="Add a diagnosis: name or ICD-10 code" />
      {term.length >= MIN_DIAGNOSIS_SEARCH_LENGTH && (
        <ul role="listbox" aria-label="Diagnoses found" className="mt-1 max-h-56 overflow-y-auto rounded-lg border border-border-subtle bg-surface-raised">
          {results.data?.length === 0 && <li className="px-3 py-2 text-[13px] text-text-secondary">No diagnosis matches.</li>}
          {(results.data ?? []).map((d) => (
            <li key={d.id}>
              <button
                type="button"
                role="option"
                aria-selected={diagnoses.some((x) => x.id === d.id)}
                onClick={() => {
                  if (!diagnoses.some((x) => x.id === d.id)) setDiagnoses([...diagnoses, { id: d.id, code: d.code, name: d.name }]);
                  setQ("");
                }}
                className="flex w-full items-baseline gap-2 px-3 py-2 text-left text-[13.5px] hover:bg-surface-sunken"
              >
                {d.code && <span className="w-14 shrink-0 font-mono text-[12px] text-text-secondary">{d.code}</span>}
                <span className="text-text-primary">{d.name}</span>
              </button>
            </li>
          ))}
        </ul>
      )}
    </Card>
  );
}

function AllergiesCard({ ctx }: { ctx: PrescriptionContext }) {
  const queryClient = useQueryClient();
  const a = ctx.allergies;
  const [q, setQ] = useState("");
  const [error, setError] = useState<string | null>(null);
  const term = useDebounced(q.trim());
  const results = useQuery({ queryKey: ["allergy-search", term], queryFn: () => searchAllergies(term), enabled: term.length >= 2 });
  const refresh = () => queryClient.invalidateQueries({ queryKey: prescriptionContextKey(ctx.visitId) });
  const onError = (e: unknown) => setError(errorText(e, "Not saved."));
  const add = useMutation({ mutationFn: (allergyId: string) => addPatientAllergy(ctx.patient.id, allergyId, null), onSuccess: () => { setQ(""); setError(null); void refresh(); }, onError });
  const remove = useMutation({
    mutationFn: (id: string) => removePatientAllergy(ctx.patient.id, id, "Removed while prescribing (recorded in error)"),
    onSuccess: () => void refresh(),
    onError,
  });
  const none = useMutation({ mutationFn: () => confirmNoKnownAllergies(ctx.patient.id), onSuccess: () => void refresh(), onError });
  return (
    <Card className="p-5">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h2 className="text-[15px] font-semibold text-text-primary">Allergies</h2>
        {a.status === "UNKNOWN" && (
          <span className="inline-flex items-center gap-1 rounded-full bg-critical-50 px-2.5 py-0.5 text-[12px] font-semibold text-critical-600">
            <ShieldAlert className="size-3.5" aria-hidden /> Not recorded
          </span>
        )}
        {a.status === "NONE_KNOWN" && (
          <span className="inline-flex items-center gap-1 rounded-full bg-success-50 px-2.5 py-0.5 text-[12px] font-semibold text-success-600">
            <BadgeCheck className="size-3.5" aria-hidden /> No known allergies
          </span>
        )}
      </div>
      <p className="mt-0.5 text-[12.5px] text-text-secondary">
        Every medicine is checked against these.
        {ctx.vitals?.allergiesNoted && <> At vitals the nurse noted: “{ctx.vitals.allergiesNoted}”.</>}
      </p>
      {error && <p role="alert" className="mt-2 text-[12.5px] text-critical-600">{error}</p>}
      <ul className="mt-3 flex flex-wrap gap-2">
        {a.allergies.map((x) => (
          <li key={x.id} className="inline-flex items-center gap-1.5 rounded-full border border-critical-500/50 bg-critical-50 py-1 pl-3 pr-1.5 text-[12.5px] text-critical-600">
            <span className="font-mono">{x.code}</span> {x.name}
            <button type="button" aria-label={`Remove ${x.name}`} disabled={remove.isPending} onClick={() => remove.mutate(x.id)} className="rounded-full p-0.5 hover:bg-critical-500/10">
              <X className="size-3.5" aria-hidden />
            </button>
          </li>
        ))}
      </ul>
      <SearchInput id="rx-allergy-search" label="Add an allergy" value={q} onChange={setQ} placeholder="Add an allergy: name or code (e.g. penicillin)" />
      {term.length >= 2 && (
        <ul role="listbox" aria-label="Allergies found" className="mt-1 max-h-56 overflow-y-auto rounded-lg border border-border-subtle bg-surface-raised">
          {results.data?.items.length === 0 && <li className="px-3 py-2 text-[13px] text-text-secondary">No allergy matches.</li>}
          {(results.data?.items ?? []).map((x) => (
            <li key={x.id}>
              <button
                type="button"
                role="option"
                aria-selected={a.allergies.some((y) => y.allergyId === x.id)}
                disabled={add.isPending}
                onClick={() => add.mutate(x.id)}
                className="flex w-full items-baseline gap-2 px-3 py-2 text-left text-[13.5px] hover:bg-surface-sunken"
              >
                <span className="w-20 shrink-0 font-mono text-[12px] text-text-secondary">{x.code}</span>
                <span className="text-text-primary">{x.name}</span>
              </button>
            </li>
          ))}
        </ul>
      )}
      {a.status !== "KNOWN" && a.status !== "NONE_KNOWN" && (
        <Button variant="secondary" className="mt-3" loading={none.isPending} onClick={() => none.mutate()}>
          Patient has no known allergies
        </Button>
      )}
    </Card>
  );
}

function GuidelineCard({
  byDiagnosis,
  products,
  chosen,
  onToggle,
  loading,
}: {
  byDiagnosis: Array<{ diagnosisId: string; name: string; productIds: string[] }>;
  products: Record<string, MedicineOption>;
  chosen: string[];
  onToggle: (id: string) => void;
  loading: boolean;
}) {
  if (byDiagnosis.length === 0) return null;
  return (
    <Card className="p-5">
      <h2 className="text-[15px] font-semibold text-text-primary">Guideline medicines</h2>
      <p className="mt-0.5 text-[12.5px] text-text-secondary">Linked to the diagnoses in the Standard Treatment Guideline. Tick the ones to prescribe.</p>
      {loading && <p className="mt-2 text-[13px] text-text-secondary">Loading…</p>}
      <div className="mt-3 flex flex-col gap-4">
        {byDiagnosis.map((d) => (
          <div key={d.diagnosisId}>
            <p className="text-[13px] font-semibold text-text-primary">{d.name}</p>
            {d.productIds.length === 0 ? (
              <p className="text-[12.5px] text-text-secondary">No medicines linked to this diagnosis. Search for a medicine below.</p>
            ) : (
              <ul className="mt-1 grid gap-1.5 md:grid-cols-2">
                {d.productIds.map((id) => {
                  const o = products[id];
                  if (!o) return null;
                  return (
                    <li key={id}>
                      <label
                        className={clsx(
                          "flex items-start gap-2.5 rounded-lg border px-3 py-2",
                          o.available === 0 && !chosen.includes(id) ? "cursor-not-allowed opacity-60" : "cursor-pointer",
                          chosen.includes(id) ? "border-brand-500 bg-brand-500/5" : "border-border-subtle hover:bg-surface-sunken",
                        )}
                        title={o.available === 0 ? "Out of stock at the pharmacy: it can't be issued" : undefined}
                      >
                        <input
                          type="checkbox"
                          checked={chosen.includes(id)}
                          disabled={o.available === 0 && !chosen.includes(id)}
                          onChange={() => onToggle(id)}
                          className="mt-0.5 size-4 accent-brand-500"
                        />
                        <span className="min-w-0 flex-1">
                          <span className="block text-[13.5px] text-text-primary">{o.name}</span>
                          <span className="block text-[12px] text-text-secondary">
                            <StockText option={o} /> · {rands(o.unitPrice)}
                            {o.baseUnit === "SEALED_PACK" ? " a pack" : " each"}
                          </span>
                          {o.allergyClashes.length > 0 && (
                            <span className="mt-0.5 inline-flex items-center gap-1 text-[12px] font-medium text-critical-600">
                              <ShieldAlert className="size-3.5" aria-hidden /> Allergy: {o.allergyClashes.join(", ")}
                            </span>
                          )}
                        </span>
                      </label>
                    </li>
                  );
                })}
              </ul>
            )}
          </div>
        ))}
      </div>
    </Card>
  );
}

function StockText({ option }: { option: MedicineOption }) {
  const unit = option.baseUnit === "SEALED_PACK" ? "pack" : "unit";
  return (
    <span className={option.available === 0 ? "font-medium text-critical-600" : option.stockLevel === "LOW" ? "text-warning-600" : undefined}>
      {option.available === 0 ? "Out of stock (can't be issued here)" : `${option.available} ${unit}${option.available === 1 ? "" : "s"} in stock`}
    </span>
  );
}

function AddMedicine({ visitId, onPick }: { visitId: string; onPick: (productId: string) => void }) {
  const [q, setQ] = useState("");
  const term = useDebounced(q.trim());
  const results = useQuery({ queryKey: ["rx-medicine-search", visitId, term], queryFn: () => searchMedicines(term, visitId), enabled: term.length >= 2 });
  return (
    <div className="mt-3">
      <SearchInput id="rx-medicine-search" label="Add another medicine" value={q} onChange={setQ} placeholder="Add another medicine: name or code" />
      {term.length >= 2 && (
        <ul role="listbox" aria-label="Medicines found" className="mt-1 max-h-60 overflow-y-auto rounded-lg border border-border-subtle bg-surface-raised">
          {results.isLoading && <li className="px-3 py-2 text-[13px] text-text-secondary">Searching…</li>}
          {results.data?.medicines.length === 0 && <li className="px-3 py-2 text-[13px] text-text-secondary">No medicine matches.</li>}
          {(results.data?.medicines ?? []).map((m) => (
            <li key={m.productId}>
              <button
                type="button"
                role="option"
                aria-selected={false}
                onClick={() => {
                  onPick(m.productId);
                  setQ("");
                }}
                className="flex w-full flex-wrap items-baseline justify-between gap-2 px-3 py-2 text-left text-[13.5px] hover:bg-surface-sunken"
              >
                <span className="text-text-primary">{m.name}</span>
                <span className={clsx("text-[12px]", m.available === 0 ? "text-critical-600" : "text-text-secondary")}>
                  {m.available === 0 ? "Out of stock" : `${m.available} in stock`}
                </span>
              </button>
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}

function MedicineRow({
  row,
  option,
  ctx,
  onChange,
  onRemove,
}: {
  row: Row;
  option: MedicineOption | undefined;
  ctx: PrescriptionContext;
  onChange: (change: Partial<Row>) => void;
  onRemove: () => void;
}) {
  if (!option) return <li className="rounded-xl border border-border-subtle p-3 text-[13px] text-text-secondary">Loading…</li>;
  const needs = courseNeeds(row, ctx.frequencies, option);
  const sealed = option.baseUnit === "SEALED_PACK";
  const qty = Number(row.quantity) || 0;
  const clash = option.allergyClashes.length > 0;
  const offGuideline = option.guidelineFor.length === 0;
  const id = (f: string) => `rx-${option.productId}-${f}`;
  const field = "h-9 w-full rounded-lg border border-border-strong bg-surface-raised px-2.5 text-[13.5px] text-text-primary outline-none focus:border-brand-400";
  return (
    <li className={clsx("rounded-xl border p-3", clash ? "border-critical-500/60" : "border-border-subtle")} aria-label={option.name}>
      <div className="flex flex-wrap items-start justify-between gap-2">
        <div className="min-w-0">
          <p className="flex items-center gap-1.5 text-[14px] font-semibold text-text-primary">
            <Pill className="size-4 shrink-0 text-brand-600" aria-hidden />
            {option.name}
          </p>
          <p className="text-[12px] text-text-secondary">
            <span className="font-mono">{option.code}</span>
            {option.atcCode && <span className="font-mono"> · {option.atcCode}</span>} · <StockText option={option} /> · {rands(option.unitPrice)}
            {sealed ? " a pack" : " each"}
            {option.guidelineFor.length > 0 && <> · guideline for {option.guidelineFor.join(", ")}</>}
          </p>
        </div>
        <div className="flex gap-1">
          <button type="button" onClick={() => onChange({ showLabel: !row.showLabel })} className="inline-flex items-center gap-1 rounded-md px-2 py-1 text-[12.5px] font-medium text-brand-600 hover:bg-brand-500/10">
            <Tag className="size-3.5" aria-hidden /> {row.showLabel ? "Hide label" : "Label"}
          </button>
          <button type="button" aria-label={`Remove ${option.name}`} onClick={onRemove} className="rounded-md p-1.5 text-critical-600 hover:bg-critical-50">
            <Trash2 className="size-4" aria-hidden />
          </button>
        </div>
      </div>

      <div className="mt-3 grid grid-cols-2 gap-2 sm:grid-cols-4 lg:grid-cols-8">
        <Field id={id("dose")} label={`Dose (${option.doseUnit})`}>
          <input id={id("dose")} inputMode="decimal" value={row.dose} onChange={(e) => onChange({ dose: e.target.value })} className={field} />
        </Field>
        <Field id={id("freq")} label="How often" wide>
          <select id={id("freq")} value={row.frequency} onChange={(e) => onChange({ frequency: e.target.value })} className={field}>
            <option value="">Select</option>
            {ctx.frequencies.map((f) => (
              <option key={f.code} value={f.code}>
                {f.code} – {f.label}
              </option>
            ))}
          </select>
        </Field>
        <Field id={id("days")} label="Days">
          <input id={id("days")} inputMode="numeric" value={row.durationDays} onChange={(e) => onChange({ durationDays: e.target.value.replace(/\D/g, "") })} className={field} />
        </Field>
        <Field id={id("route")} label="Route">
          <select id={id("route")} value={row.route} onChange={(e) => onChange({ route: e.target.value })} className={field}>
            <option value="">—</option>
            {ctx.routes.map((r) => (
              <option key={r} value={r}>
                {r}
              </option>
            ))}
          </select>
        </Field>
        <Field id={id("qty")} label={sealed ? "Packs to issue" : "Quantity"}>
          <input
            id={id("qty")}
            inputMode="numeric"
            value={row.quantity}
            onChange={(e) => onChange({ quantity: e.target.value.replace(/\D/g, ""), quantityTouched: true })}
            className={clsx(field, qty > option.available && "border-critical-500")}
          />
        </Field>
        <Field id={id("rep")} label="Repeats">
          <select id={id("rep")} value={row.repeats} onChange={(e) => onChange({ repeats: e.target.value })} className={field}>
            {Array.from({ length: 12 }, (_, i) => (
              <option key={i} value={String(i)}>
                {i}
              </option>
            ))}
          </select>
        </Field>
        <div className="col-span-2 flex flex-col justify-end text-[12px] text-text-secondary">
          {needs ? (
            <span>
              Course: {needs.units} {option.doseUnit === "mL" || needs.units === 1 ? option.doseUnit : `${option.doseUnit}s`}
              {sealed && option.packContents ? ` → ${needs.quantity} pack${needs.quantity === 1 ? "" : "s"} of ${option.packContents}` : ""}
            </span>
          ) : (
            <span>Enter the dose, how often and the days to work out the quantity.</span>
          )}
          {qty > 0 && <span className="font-medium text-text-primary">Cost: {rands(qty * (option.unitPrice ?? 0))}</span>}
          {qty > option.available && <span className="font-medium text-critical-600">Only {option.available} in stock</span>}
        </div>
      </div>

      <div className="mt-2 grid gap-2 md:grid-cols-2">
        <Field id={id("inst")} label="Instructions (on the label)">
          <input id={id("inst")} maxLength={300} value={row.instructions} placeholder="e.g. Take after meals" onChange={(e) => onChange({ instructions: e.target.value })} className={field} />
        </Field>
        <Field id={id("note")} label="Medication note (for the pharmacy)">
          <input id={id("note")} maxLength={500} value={row.note} onChange={(e) => onChange({ note: e.target.value })} className={field} />
        </Field>
      </div>

      {(clash || offGuideline) && (
        <div className={clsx("mt-2 rounded-lg border px-3 py-2", clash ? "border-critical-500/50 bg-critical-50" : "border-warning-500/40 bg-warning-50")}>
          <p className={clsx("flex items-start gap-1.5 text-[13px] font-medium", clash ? "text-critical-600" : "text-text-primary")}>
            <AlertTriangle className="mt-0.5 size-4 shrink-0" aria-hidden />
            {clash
              ? `The patient is allergic to ${option.allergyClashes.join(", ")}.`
              : "Not in the treatment guideline for the chosen diagnoses."}
          </p>
          <label htmlFor={id("why")} className="mt-1.5 block text-[12.5px] font-medium text-text-primary">
            Your reason to prescribe it
          </label>
          <input id={id("why")} maxLength={500} value={row.overrideReason} onChange={(e) => onChange({ overrideReason: e.target.value })} className={clsx(field, "mt-1")} />
        </div>
      )}

      {row.showLabel && (
        <div className="mt-3">
          <MedicineLabel
            label={{
              clinicName: ctx.dispensingPharmacy.name,
              clinicPhone: ctx.dispensingPharmacy.phone,
              patientName: ctx.patient.name,
              medicine: option.name,
              directions: directionsText(row, ctx.frequencies, option),
              instructions: row.instructions || null,
              quantity: `${row.quantity || "?"} ${sealed ? "pack" : option.doseUnit}${row.quantity === "1" ? "" : "s"}`,
              repeats: Number(row.repeats) || 0,
              date: new Date().toLocaleDateString("en-GB"),
              reference: ctx.visitNumber,
              prescriber: ctx.prescriber.name,
            }}
          />
        </div>
      )}
    </li>
  );
}

function Field({ id, label, children, wide }: { id: string; label: string; children: React.ReactNode; wide?: boolean }) {
  return (
    <div className={clsx("flex min-w-0 flex-col gap-1", wide && "col-span-2")}>
      <label htmlFor={id} className="text-[12px] font-medium text-text-secondary">
        {label}
      </label>
      {children}
    </div>
  );
}

