import { useEffect, useState, type ReactNode } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import clsx from "clsx";
import { FileSignature, ShieldCheck, ShieldX } from "lucide-react";
import { useAuth } from "@/auth/AuthContext";
import { ApiError } from "@/shared/api/client";
import {
  ACKNOWLEDGEMENT_LABEL,
  AGE_OF_OWN_CONSENT,
  consentFormsKey,
  fetchConsentSignature,
  listConsentForms,
  signConsentForm,
  type ConsentAcknowledgement,
  type ConsentDecision,
  type ConsentForm,
  type ConsentSigner,
} from "@/shared/api/patientCare";
import type { VisitLookup } from "@/shared/api/visits";
import { Button } from "@/shared/components/Button";
import { Card } from "@/shared/components/Card";
import { ChoiceChips } from "@/shared/components/ChoiceChips";
import { Input } from "@/shared/components/Input";
import { SignaturePad } from "@/shared/components/SignaturePad";
import { ageInYears, formatDateTime } from "./format";

const DECISIONS: Array<{ value: ConsentDecision; label: string }> = [
  { value: "CONSENT", label: "Yes, consents" },
  { value: "REFUSAL", label: "No, refuses" },
];
const SIGNERS: Array<{ value: ConsentSigner; label: string }> = [
  { value: "PATIENT", label: "The patient" },
  { value: "GUARDIAN", label: "A parent or guardian" },
];
const ACKNOWLEDGEMENTS = Object.keys(ACKNOWLEDGEMENT_LABEL) as ConsentAcknowledgement[];

// Consent to (or refusal of) a test, treatment or procedure, signed by the
// patient or their parent/guardian and the health worker. Every form the
// patient has signed is listed, this visit's first.
export function ConsentTab({ visit, canSign }: { visit: VisitLookup; canSign: boolean }) {
  const forms = useQuery({ queryKey: consentFormsKey(visit.patient.id), queryFn: () => listConsentForms(visit.patient.id) });
  const [signing, setSigning] = useState(false);
  const all = forms.data ?? [];
  const thisVisit = all.filter((f) => f.visitId === visit.visitId);
  const earlier = all.filter((f) => f.visitId !== visit.visitId);

  return (
    <div className="flex flex-col gap-4">
      <Card className="p-5">
        <div className="flex flex-wrap items-start justify-between gap-3">
          <div>
            <h2 className="text-[15px] font-semibold text-text-primary">Consent forms on this visit</h2>
            <p className="mt-0.5 text-[13px] text-text-secondary">
              {thisVisit.length === 0 ? "None signed yet." : `${thisVisit.length} signed.`}
            </p>
          </div>
          {canSign && !signing && (
            <Button icon={<FileSignature className="size-4" aria-hidden />} onClick={() => setSigning(true)}>
              Sign a consent form
            </Button>
          )}
        </div>
        {thisVisit.length > 0 && <ConsentList forms={thisVisit} />}
      </Card>

      {signing && <SignConsentForm visit={visit} onDone={() => setSigning(false)} />}

      {earlier.length > 0 && (
        <Card className="p-5">
          <h2 className="text-[15px] font-semibold text-text-primary">Earlier visits</h2>
          <ConsentList forms={earlier} showVisit />
        </Card>
      )}
    </div>
  );
}

function ConsentList({ forms, showVisit = false }: { forms: ConsentForm[]; showVisit?: boolean }) {
  const [open, setOpen] = useState<string | null>(null);
  return (
    <ul className="mt-4 flex flex-col gap-2">
      {forms.map((f) => {
        const Icon = f.decision === "CONSENT" ? ShieldCheck : ShieldX;
        return (
          <li key={f.id} className="rounded-xl border border-border-subtle">
            <button
              type="button"
              aria-expanded={open === f.id}
              onClick={() => setOpen(open === f.id ? null : f.id)}
              className="flex w-full items-start gap-3 p-3.5 text-left hover:bg-surface-sunken/60 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-brand-400"
            >
              <Icon
                className={clsx("mt-0.5 size-5 shrink-0", f.decision === "CONSENT" ? "text-success-600" : "text-critical-600")}
                aria-hidden
              />
              <span className="min-w-0 flex-1">
                <span className="block text-[14px] font-semibold text-text-primary">
                  {f.decision === "CONSENT" ? "Consented to" : "Refused"}: {f.procedure}
                </span>
                <span className="block text-[12.5px] text-text-secondary">
                  {showVisit && f.visitNumber ? `${f.visitNumber} · ` : ""}
                  {formatDateTime(f.signedAt)} · signed by {f.signedBy === "GUARDIAN" ? `${f.guardianName} (parent/guardian)` : "the patient"}
                  {f.healthWorkerName ? ` · with ${f.healthWorkerName}` : ""}
                </span>
              </span>
            </button>
            {open === f.id && <ConsentDetail form={f} />}
          </li>
        );
      })}
    </ul>
  );
}

function ConsentDetail({ form }: { form: ConsentForm }) {
  return (
    <div className="border-t border-border-subtle p-3.5">
      <p className="mb-3 text-[13.5px] leading-relaxed text-text-primary">{form.statement}</p>
      {form.acknowledgements.length > 0 && (
        <ul className="mb-3 list-disc pl-5 text-[13px] text-text-secondary">
          {form.acknowledgements.map((a) => (
            <li key={a}>{ACKNOWLEDGEMENT_LABEL[a]}</li>
          ))}
        </ul>
      )}
      <div className="grid gap-3 sm:grid-cols-2">
        <SignatureImage id={form.id} party="CLIENT" label={form.signedBy === "GUARDIAN" ? "Parent / guardian" : "Patient"} />
        <SignatureImage id={form.id} party="HEALTH_WORKER" label={form.healthWorkerName ?? "Health worker"} />
      </div>
    </div>
  );
}

function SignatureImage({ id, party, label }: { id: string; party: "CLIENT" | "HEALTH_WORKER"; label: string }) {
  const [url, setUrl] = useState<string | null>(null);
  const [failed, setFailed] = useState(false);
  useEffect(() => {
    let current: string | null = null;
    let cancelled = false;
    fetchConsentSignature(id, party)
      .then((u) => {
        if (cancelled) URL.revokeObjectURL(u);
        else setUrl((current = u));
      })
      .catch(() => !cancelled && setFailed(true));
    return () => {
      cancelled = true;
      if (current) URL.revokeObjectURL(current);
    };
  }, [id, party]);
  return (
    <figure className="rounded-lg border border-border-subtle bg-white p-2">
      <div className="flex h-24 items-center justify-center">
        {url ? (
          <img src={url} alt={`Signature: ${label}`} className="max-h-full max-w-full" />
        ) : (
          <span className="text-[12px] text-neutral-500">{failed ? "Signature unavailable" : "Loading…"}</span>
        )}
      </div>
      <figcaption className="mt-1 text-center text-[12px] text-neutral-600">{label}</figcaption>
    </figure>
  );
}

// A blank on the form that the system has already filled in.
function Filled({ children }: { children: ReactNode }) {
  return <span className="border-b-2 border-border-strong px-1 font-semibold">{children}</span>;
}

// Today as the form writes it, 18/11/2026.
const todaySlashed = () => new Date().toLocaleDateString("en-GB");

function SignConsentForm({ visit, onDone }: { visit: VisitLookup; onDone: () => void }) {
  const { user } = useAuth();
  const queryClient = useQueryClient();
  const age = ageInYears(visit.patient.dateOfBirth);
  const childMustHaveGuardian = age < AGE_OF_OWN_CONSENT;
  const patientName = `${visit.patient.firstName} ${visit.patient.lastName}`;

  const [decision, setDecision] = useState<ConsentDecision | "">("");
  const [procedure, setProcedure] = useState("");
  const [signedBy, setSignedBy] = useState<ConsentSigner | "">(childMustHaveGuardian ? "GUARDIAN" : "");
  const [guardianName, setGuardianName] = useState("");
  const [acknowledged, setAcknowledged] = useState<ConsentAcknowledgement[]>([]);
  const [clientSignature, setClientSignature] = useState<Blob | null>(null);
  const [workerSignature, setWorkerSignature] = useState<Blob | null>(null);
  const [showErrors, setShowErrors] = useState(false);

  const errors = {
    decision: !decision ? "Say whether the patient consents." : undefined,
    procedure: !procedure.trim() ? "Enter the test, treatment or procedure." : undefined,
    signedBy: !signedBy ? "Say who is signing." : undefined,
    guardianName: signedBy === "GUARDIAN" && !guardianName.trim() ? "Enter the parent or guardian's name." : undefined,
    clientSignature: !clientSignature ? (signedBy === "GUARDIAN" ? "The parent or guardian must sign." : "The patient must sign.") : undefined,
    workerSignature: !workerSignature ? "You must sign as the health worker." : undefined,
  };
  const hasErrors = Object.values(errors).some(Boolean);

  const save = useMutation({
    mutationFn: () =>
      signConsentForm(visit.visitId, {
        decision: decision as ConsentDecision,
        procedure: procedure.trim(),
        signedBy: signedBy as ConsentSigner,
        guardianName: signedBy === "GUARDIAN" ? guardianName.trim() : null,
        acknowledgements: decision === "REFUSAL" ? acknowledged : [],
        clientSignature: clientSignature as Blob,
        healthWorkerSignature: workerSignature as Blob,
      }),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: consentFormsKey(visit.patient.id) });
      onDone();
    },
  });

  const guardian = signedBy === "GUARDIAN";
  const refusal = decision === "REFUSAL";

  return (
    <Card className="p-5">
      <h2 className="text-[15px] font-semibold text-text-primary">New consent form</h2>
      <div className="mt-4 flex flex-col gap-5">
        <ChoiceChips
          label="Does the patient consent to the procedure?"
          required
          options={DECISIONS}
          value={decision}
          onChange={setDecision}
          error={showErrors ? errors.decision : undefined}
        />
        <ChoiceChips
          label="Who is signing?"
          required
          options={childMustHaveGuardian ? SIGNERS.filter((s) => s.value === "GUARDIAN") : SIGNERS}
          value={signedBy}
          onChange={setSignedBy}
          hint={childMustHaveGuardian ? `${visit.patient.firstName} is under ${AGE_OF_OWN_CONSENT}: a parent or guardian signs.` : undefined}
          error={showErrors ? errors.signedBy : undefined}
        />
        {decision && signedBy && (
          // The City of Tshwane's form, with the patient, clinic and date
          // filled in; only the blanks that need a person are typed.
          <section
            aria-label={refusal ? "Refusal of clinic treatment form" : "Consent form"}
            className="rounded-xl border border-border-strong bg-surface-sunken/40 p-5"
          >
            <h3 className="mb-4 text-center text-[13px] font-bold uppercase tracking-[0.14em] text-text-primary">
              {refusal ? "Refusal of clinic treatment form" : "Consent form"}
            </h3>
            {refusal && (
              <fieldset className="mb-5">
                <legend className="mb-2 text-[13.5px] text-text-primary">
                  I acknowledge the following <span className="text-text-secondary">(please tick all that apply):</span>
                </legend>
                <div className="flex flex-col gap-2">
                  {ACKNOWLEDGEMENTS.map((a) => (
                    <label key={a} className="flex items-start gap-2.5 text-[13.5px] text-text-primary">
                      <input
                        type="checkbox"
                        className="mt-0.5 size-4 shrink-0 accent-brand-600"
                        checked={acknowledged.includes(a)}
                        onChange={(e) => setAcknowledged((all) => (e.target.checked ? [...all, a] : all.filter((x) => x !== a)))}
                      />
                      {ACKNOWLEDGEMENT_LABEL[a]}
                    </label>
                  ))}
                </div>
              </fieldset>
            )}
            <p className="text-[14.5px] leading-[2.4] text-text-primary">
              I{" "}
              {guardian ? (
                <input
                  aria-label="Name of Parent/Guardian"
                  placeholder="Name of Parent/Guardian"
                  value={guardianName}
                  maxLength={200}
                  onChange={(e) => setGuardianName(e.target.value)}
                  className={clsx(
                    "w-64 max-w-full border-b-2 bg-transparent px-1 font-semibold text-text-primary outline-none placeholder:font-normal placeholder:text-text-secondary focus:border-brand-500",
                    showErrors && errors.guardianName ? "border-critical-500" : "border-border-strong",
                  )}
                />
              ) : (
                <Filled>{patientName}</Filled>
              )}{" "}
              {refusal
                ? guardian
                  ? <>the parent/guardian refuses that <Filled>{patientName}</Filled> undergo the following test, treatment or procedure:</>
                  : "refuse to undergo the following test, treatment or procedure:"
                : guardian
                  ? <>Parent/Guardian gives permission for <Filled>{patientName}</Filled> to undergo the following procedure/test:</>
                  : "give permission to undergo the following procedure:"}
            </p>
            {showErrors && errors.guardianName && <p className="text-[12.5px] text-critical-600">{errors.guardianName}</p>}
            <div className="my-2">
              <Input
                label="Procedure/Test"
                required
                value={procedure}
                maxLength={500}
                onChange={(e) => setProcedure(e.target.value)}
                hint="Indicate the test or procedure and the site or relevant side of the body involved."
                error={showErrors ? errors.procedure : undefined}
              />
            </div>
            <p className="text-[14.5px] leading-[2.4] text-text-primary">
              {refusal ? "at" : "to be done at"} <Filled>{visit.facilityName}</Filled> on <Filled>{todaySlashed()}</Filled>.
            </p>
          </section>
        )}
        <div className="grid gap-4 md:grid-cols-2">
          <div>
            <p className="mb-1.5 text-[13px] font-medium text-text-primary">
              Signature of Client / Parent / Guardian <span className="text-danger-500">*</span>
            </p>
            <SignaturePad onChange={setClientSignature} disabled={save.isPending} prompt={signedBy === "GUARDIAN" ? "Parent or guardian signs here" : "Patient signs here"} />
            {showErrors && errors.clientSignature && <p className="mt-1 text-[12.5px] text-critical-600">{errors.clientSignature}</p>}
          </div>
          <div>
            <p className="mb-1.5 text-[13px] font-medium text-text-primary">
              Signature of Counsellor / Healthcare worker{user ? ` (${user.firstName} ${user.lastName})` : ""}{" "}
              <span className="text-danger-500">*</span>
            </p>
            <SignaturePad onChange={setWorkerSignature} disabled={save.isPending} prompt="Health worker signs here" />
            {showErrors && errors.workerSignature && <p className="mt-1 text-[12.5px] text-critical-600">{errors.workerSignature}</p>}
          </div>
        </div>
        {save.isError && (
          <p role="alert" className="rounded-lg bg-critical-50 px-3 py-2 text-[13px] text-critical-600">
            {save.error instanceof ApiError ? save.error.message : "The form wasn't saved. Try again."}
          </p>
        )}
        <div className="flex justify-end gap-2">
          <Button variant="secondary" onClick={onDone} disabled={save.isPending}>
            Cancel
          </Button>
          <Button
            loading={save.isPending}
            icon={<FileSignature className="size-4" aria-hidden />}
            onClick={() => {
              setShowErrors(true);
              if (!hasErrors) save.mutate();
            }}
          >
            Save signed form
          </Button>
        </div>
      </div>
    </Card>
  );
}
