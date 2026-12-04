import { useEffect, useMemo, useState, type ReactNode } from "react";
import { Link, useSearchParams } from "react-router-dom";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import clsx from "clsx";
import { AlertTriangle, ArrowLeft, CheckCircle2, DoorOpen, HeartPulse, History, Info, Search, UserRound } from "lucide-react";
import { useAuth } from "@/auth/AuthContext";
import { canTakeVitals } from "@/auth/roles";
import { defaultFacilityId, getFacilities } from "@/shared/api/facilities";
import { consultationRoomsKey, listConsultationRooms } from "@/shared/api/consultationRooms";
import {
  getVisitVitals,
  RECAPTURE_REASON_LABEL,
  recordVitals,
  URINE_ABNORMAL,
  type AdditionalObservations,
  type AllergyStatus,
  type RecaptureReason,
  type TriageAssessment,
} from "@/shared/api/triage";
import { getVisit, getVisitByNumber, listVisits, type VisitLookup } from "@/shared/api/visits";
import { ApiError } from "@/shared/api/client";
import { Button } from "@/shared/components/Button";
import { Card } from "@/shared/components/Card";
import { ChoiceChips } from "@/shared/components/ChoiceChips";
import { PageHeader } from "@/shared/components/PageHeader";
import { Select } from "@/shared/components/Select";
import { useServiceStreams } from "@/shared/lib/useServiceStreams";
import { VISIT_STATUS_OPTIONS } from "@/shared/lib/visitOptions";
import { generateUUID } from "@/utils/uuid";
import { URINALYSIS_ITEMS } from "@/patient/AdditionalVitals";
import {
  ageOn,
  ageText,
  bloodPressureFinding,
  bmiFinding,
  bmiOf,
  childWeightFinding,
  fahrenheitToCelsius,
  fieldsFor,
  glucoseFinding,
  headCircumferenceFinding,
  muacFinding,
  parseBloodPressure,
  pulseFinding,
  respirationFinding,
  rhesusFinding,
  temperatureFinding,
  urinalysisFinding,
  type Finding,
  type PatientAge,
} from "./vitalsRules";

// Clinical Services -> Vitals, the way the City of Tshwane takes vitals: choose
// the clinic, enter the visit number (MPI, name and age fill in), take the
// vitals — each one is checked against the patient's age as it is typed (e.g.
// Fever) — record allergies, and optionally send the patient on to a
// consultation room. Which measurements are asked depends on age and sex.
// Vitals can be taken again later in the visit (a long wait, a change in
// condition, the doctor asks): the earlier reading stays, the new one says
// why, and each field shows its earlier value so the change is plain.

function today(): string {
  const d = new Date();
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
}
const timeFormat = new Intl.DateTimeFormat("en-ZA", { hour: "2-digit", minute: "2-digit" });
const dateTimeFormat = new Intl.DateTimeFormat("en-ZA", { dateStyle: "medium", timeStyle: "short" });
const num = (text: string): number => (text.trim() === "" ? NaN : Number(text.replace(",", ".")));

interface FormState {
  temperature: string;
  temperatureUnit: "C" | "F";
  respiration: string;
  bloodPressure: string;
  pulse: string;
  glucose: string;
  weight: string;
  height: string;
  headCircumference: string;
  headCircumferenceClinicallyIndicated: boolean;
  muac: string;
  peakFlow: string;
  urinalysis: string[]; // keys of URINALYSIS_ITEMS ticked
  urinalysisNote: string;
  pregnancyTest: "" | PregnancyResult;
  pregnancyWeeks: string;
  haemoglobin: string;
  rhesus: "" | "POSITIVE" | "NEGATIVE" | "NOT_DONE";
  notes: string;
  allergies: "" | "YES" | "NO" | "UNKNOWN";
  allergyList: string;
  refer: "" | "YES" | "NO";
  roomId: string;
  recaptureReason: "" | RecaptureReason;
}

const EMPTY: FormState = {
  temperature: "",
  temperatureUnit: "C",
  respiration: "",
  bloodPressure: "",
  pulse: "",
  glucose: "",
  weight: "",
  height: "",
  headCircumference: "",
  headCircumferenceClinicallyIndicated: false,
  muac: "",
  peakFlow: "",
  urinalysis: [],
  urinalysisNote: "",
  pregnancyTest: "",
  pregnancyWeeks: "",
  haemoglobin: "",
  rhesus: "",
  notes: "",
  allergies: "",
  allergyList: "",
  refer: "",
  roomId: "",
  recaptureReason: "",
};

const RECAPTURE_OPTIONS = (Object.keys(RECAPTURE_REASON_LABEL) as RecaptureReason[]).map((value) => ({
  value,
  label: RECAPTURE_REASON_LABEL[value],
}));

const ALLERGY_FROM_STATUS: Record<AllergyStatus, FormState["allergies"]> = { KNOWN: "YES", NONE_KNOWN: "NO", UNKNOWN: "UNKNOWN" };

// How long ago a reading was taken, e.g. "2 h 14 min ago".
function sinceText(iso: string): string {
  const minutes = Math.max(0, Math.round((Date.now() - new Date(iso).getTime()) / 60_000));
  if (minutes < 1) return "just now";
  if (minutes < 60) return `${minutes} min ago`;
  const hours = Math.floor(minutes / 60);
  return minutes % 60 ? `${hours} h ${minutes % 60} min ago` : `${hours} h ago`;
}

// The measurements compared between an earlier reading and a new one.
const COMPARED: Array<{ label: string; unit: string; get: (r: TriageAssessment) => number | null | undefined }> = [
  { label: "Temperature", unit: "°C", get: (r) => r.temperatureCelsius },
  { label: "Respiration", unit: "breaths/min", get: (r) => r.respiratoryRate },
  { label: "Pulse", unit: "bpm", get: (r) => r.heartRate },
  { label: "Blood glucose", unit: "mmol/L", get: (r) => r.additionalObservations?.glucoseMmolL },
  { label: "Weight", unit: "kg", get: (r) => r.additionalObservations?.weightKg },
  { label: "Height", unit: "cm", get: (r) => r.additionalObservations?.heightCm },
  { label: "Head circumference", unit: "cm", get: (r) => r.additionalObservations?.headCircumferenceCm },
  { label: "MUAC", unit: "cm", get: (r) => r.additionalObservations?.muacCm },
  { label: "Peak flow", unit: "L/min", get: (r) => r.additionalObservations?.peakFlowLpm },
  { label: "HB", unit: "g/dL", get: (r) => r.additionalObservations?.haemoglobinGdl },
];

const bpText = (r: TriageAssessment) => (r.systolicBp != null && r.diastolicBp != null ? `${r.systolicBp}/${r.diastolicBp}` : null);

// The values a reading has, for the earlier-reading summary.
export function readingValues(r: TriageAssessment): Array<{ label: string; value: string }> {
  const values = COMPARED.map(({ label, unit, get }) => {
    const measured = get(r);
    const finding = label === "Head circumference" ? r.additionalObservations?.headCircumferenceFinding : null;
    const findingText = finding === "NORMAL_SIZE" ? " · Normal size"
      : finding === "ABNORMAL_SIZE" ? " · Abnormal size" : "";
    return { label, value: measured == null ? null : `${measured} ${unit}${findingText}` };
  });
  const bp = bpText(r);
  if (bp) values.splice(3, 0, { label: "Blood pressure", value: `${bp} mmHg` });
  return values.filter((v): v is { label: string; value: string } => v.value != null);
}

const signed = (n: number) => (n > 0 ? `+${n}` : n < 0 ? `−${Math.abs(n)}` : "0");
const round1 = (n: number) => Math.round(n * 10) / 10;

type SavedReading = { reading: TriageAssessment; previous: TriageAssessment | null; visit: VisitLookup; roomName: string | null };

// Asked of female patients 13 and older (fieldsFor); one must be chosen.
type PregnancyResult = "POSITIVE" | "NEGATIVE" | "NOT_TESTED";
const PREGNANCY_OPTIONS: Array<{ value: PregnancyResult; label: string }> = [
  { value: "POSITIVE", label: "Positive" },
  { value: "NEGATIVE", label: "Negative" },
  { value: "NOT_TESTED", label: "Not tested" },
];
const isPregnancyResult = (v: string | null | undefined): v is PregnancyResult =>
  v === "POSITIVE" || v === "NEGATIVE" || v === "NOT_TESTED";

const ALLERGY_TO_STATUS: Record<"YES" | "NO" | "UNKNOWN", AllergyStatus> = { YES: "KNOWN", NO: "NONE_KNOWN", UNKNOWN: "UNKNOWN" };

export function VitalsPage() {
  const [params, setParams] = useSearchParams();
  const { user } = useAuth();
  const canRecord = canTakeVitals(user?.role);
  const facilitiesQuery = useQuery({ queryKey: ["facilities"], queryFn: getFacilities });
  const clinics = useMemo(
    () => (facilitiesQuery.data ?? []).filter((f) => f.type === "CLINIC" || f.type === "HOSPITAL"),
    [facilitiesQuery.data],
  );
  const [facilityId, setFacilityId] = useState("");
  useEffect(() => {
    const preferred = defaultFacilityId(clinics);
    if (!facilityId && preferred) setFacilityId(preferred);
  }, [facilityId, clinics]);

  const [visitInput, setVisitInput] = useState("");
  const [visit, setVisit] = useState<VisitLookup | null>(null);
  const [lookupError, setLookupError] = useState<string | null>(null);
  const [looking, setLooking] = useState(false);
  const [saved, setSaved] = useState<SavedReading | null>(null);
  // Opened from a consultation (Recapture vitals there): offer the way back.
  const backToConsultation = params.get("back") === "consultation";
  // Opened from Patient Care (Add new vitals): back to the visit there.
  const backToCare = params.get("back") === "care";

  async function findVisit(number: string) {
    const value = number.trim();
    if (!value) return;
    setLooking(true);
    setLookupError(null);
    try {
      const found = await getVisitByNumber(value);
      setVisit(found);
      setVisitInput(found.visitNumber);
      setFacilityId(found.facilityId);
      setSaved(null);
    } catch (error) {
      setVisit(null);
      setLookupError(error instanceof ApiError ? error.message : "That visit couldn't be found.");
    } finally {
      setLooking(false);
    }
  }

  // Take vitals on the patient record opens this page with ?visitId=.
  const linkedVisitId = params.get("visitId");
  useEffect(() => {
    if (!linkedVisitId) return;
    void getVisit(linkedVisitId)
      .then((v) => findVisit(v.visitNumber))
      .catch(() => setLookupError("That visit couldn't be found."));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [linkedVisitId]);

  // Today's visits at the clinic, to pick from while typing the number.
  const todaysVisits = useQuery({
    queryKey: ["visits", "list", facilityId, today(), "vitals-picker"],
    queryFn: () => listVisits({ facilityId, from: today(), to: today(), page: 0, size: 100 }),
    enabled: !!facilityId,
    refetchInterval: 30_000,
  });
  const suggestions = todaysVisits.data?.items ?? [];
  const visitsToday = todaysVisits.data?.totalItems ?? suggestions.length;

  // The visit's readings so far: a recapture shows the latest and asks why.
  const readings = useQuery({
    queryKey: ["visit-vitals", visit?.visitId],
    queryFn: () => getVisitVitals(visit!.visitId),
    enabled: !!visit,
  });
  const activeReadings = (readings.data?.items ?? []).filter((r) => r.status === "ACTIVE");
  const previous = activeReadings.at(-1) ?? null;

  function startOver() {
    setVisit(null);
    setVisitInput("");
    setSaved(null);
    setLookupError(null);
    if (params.get("visitId") || params.get("back")) {
      const next = new URLSearchParams(params);
      next.delete("visitId");
      next.delete("back");
      setParams(next, { replace: true });
    }
  }

  return (
    <div className="mx-auto flex w-full max-w-5xl flex-col gap-5">
      <PageHeader
        title="Vitals"
        description="Enter the visit number, take the patient's vitals and send them on to a consultation room."
      />

      {!canRecord && (
        <p role="note" className="flex items-start gap-2.5 rounded-xl border border-border-subtle bg-surface-sunken/60 px-4 py-3 text-[13.5px] text-text-primary">
          <Info className="mt-0.5 size-4 shrink-0 text-text-accent" aria-hidden />
          <span>
            Vitals are recorded by clinical staff — a professional nurse, doctor, clinician or occupational health
            practitioner. You're signed in as {user?.role === "ORG_ADMIN" ? "the organisation admin" : user?.role ?? "another role"},
            so you can look a visit up here but not record its vitals.
          </span>
        </p>
      )}

      <Card className="p-5">
        <div className="grid gap-4 md:grid-cols-[minmax(0,1fr)_minmax(0,1.4fr)]">
          <Select
            label="Clinic"
            required
            options={clinics.map((c) => ({ value: c.id, label: c.name }))}
            value={facilityId}
            onChange={(e) => {
              setFacilityId(e.target.value);
              startOver();
            }}
          />
          <form
            onSubmit={(e) => {
              e.preventDefault();
              void findVisit(visitInput);
            }}
          >
            <label htmlFor="vitals-visit-no" className="mb-1.5 block text-[13px] font-medium text-text-primary">
              Visit No <span className="text-danger-500">*</span>
            </label>
            <div className="flex gap-2">
              <div className="relative flex-1">
                <Search className="pointer-events-none absolute inset-y-0 left-3 my-auto size-4 text-text-secondary" aria-hidden />
                <input
                  id="vitals-visit-no"
                  list="vitals-visit-suggestions"
                  value={visitInput}
                  onChange={(e) => {
                    setVisitInput(e.target.value);
                    const exact = suggestions.find((s) => s.visitNumber.toUpperCase() === e.target.value.trim().toUpperCase());
                    if (exact) void findVisit(exact.visitNumber);
                  }}
                  placeholder="e.g. VST261117-03"
                  autoComplete="off"
                  className="h-11 w-full rounded-lg border border-border-strong bg-surface-raised pl-10 pr-3 font-mono text-[15px] uppercase text-text-primary outline-none placeholder:font-sans placeholder:normal-case focus:border-brand-400 focus:ring-2 focus:ring-brand-100"
                />
                <datalist id="vitals-visit-suggestions">
                  {suggestions.map((s) => (
                    <option key={s.visitId} value={s.visitNumber}>
                      {`${s.firstName} ${s.lastName} · ${VISIT_STATUS_OPTIONS.find((o) => o.value === s.status)?.label ?? s.status}`}
                    </option>
                  ))}
                </datalist>
              </div>
              <Button type="submit" loading={looking} disabled={!visitInput.trim()}>
                Find
              </Button>
            </div>
            <p className="mt-1.5 text-[12.5px] text-text-secondary">
              {visitsToday > 0
                ? `${visitsToday} visit${visitsToday === 1 ? "" : "s"} at this clinic today — start typing to pick one.`
                : "Type the number from the patient's ticket or visit."}
            </p>
          </form>
        </div>
        {lookupError && (
          <p role="alert" className="mt-3 rounded-lg bg-critical-50 px-3 py-2 text-[13px] text-critical-600">
            {lookupError}
          </p>
        )}
        {visit && <PatientStrip visit={visit} />}
      </Card>

      {saved ? (
        <SavedCard saved={saved} onNext={startOver} backToConsultation={backToConsultation} backToCare={backToCare} />
      ) : visit ? (
        <>
          {previous && <EarlierReadings readings={activeReadings} names={readings.data?.capturedByNames ?? {}} />}
          {canRecord && !readings.isPending && (
            <VitalsForm key={visit.visitId} visit={visit} previous={previous} onSaved={setSaved} />
          )}
        </>
      ) : null}
    </div>
  );
}

function PatientStrip({ visit }: { visit: VisitLookup }) {
  const streams = useServiceStreams();
  const age = ageOn(visit.patient.dateOfBirth);
  return (
    <div className="mt-4 rounded-xl border border-border-subtle bg-surface-sunken/40 p-4">
      <dl className="grid gap-x-6 gap-y-3 sm:grid-cols-2 lg:grid-cols-4">
        <Fact label="Master Patient Index" value={<span className="font-mono">{visit.patient.mpiNumber}</span>} />
        <Fact label="Patient name" value={`${visit.patient.firstName} ${visit.patient.lastName}`} />
        <Fact label="Age" value={`${ageText(age)} · ${visit.patient.gender.charAt(0)}${visit.patient.gender.slice(1).toLowerCase()}`} />
        <Fact
          label="Visit"
          value={`${dateTimeFormat.format(new Date(visit.visitDateTime))} · ${streams.label(visit.serviceStream)}${visit.tokenCode ? ` · ${visit.tokenCode}` : ""}`}
        />
      </dl>
    </div>
  );
}

// Vitals already taken for this visit: the latest reading, when and by whom.
function EarlierReadings({ readings, names }: { readings: TriageAssessment[]; names: Record<string, string> }) {
  const latest = readings[readings.length - 1];
  const older = readings.slice(0, -1).reverse();
  const by = names[latest.capturedByUserId];
  return (
    <Card className="p-5">
      <h2 className="flex items-center gap-2 text-[15px] font-semibold text-text-primary">
        <History className="size-4 text-brand-600" aria-hidden />
        Vitals already taken for this visit
      </h2>
      <p className="mt-0.5 text-[13px] text-text-secondary">
        {timeFormat.format(new Date(latest.observedAt))} · {sinceText(latest.observedAt)}
        {by ? ` · by ${by}` : ""}
        {latest.recaptureReason ? ` · retaken (${RECAPTURE_REASON_LABEL[latest.recaptureReason].toLowerCase()})` : ""}
      </p>
      <ul className="mt-3 flex flex-wrap gap-2">
        {readingValues(latest).map(({ label, value }) => (
          <li key={label} className="rounded-lg bg-surface-sunken px-3 py-1.5 text-[13px] text-text-primary">
            <span className="text-text-secondary">{label}</span> <span className="font-semibold tabular-nums">{value}</span>
          </li>
        ))}
      </ul>
      {older.length > 0 && (
        <p className="mt-3 text-[12.5px] text-text-secondary">
          Earlier this visit:{" "}
          {older
            .map((r) => `${timeFormat.format(new Date(r.observedAt))}${r.recaptureReason ? ` (${RECAPTURE_REASON_LABEL[r.recaptureReason].toLowerCase()})` : ""}`)
            .join(", ")}
        </p>
      )}
    </Card>
  );
}

// Under a field when vitals are retaken: the earlier value and how it changed.
function EarlierValue({ at, before, now, unit }: { at: string; before: number | null | undefined; now: number; unit: string }) {
  if (before == null) return null;
  const change = Number.isFinite(now) ? round1(now - before) : null;
  return (
    <p className="mt-1 text-[12px] text-text-secondary">
      At {at}: <span className="tabular-nums">{before} {unit}</span>
      {change != null && <span className="font-medium text-text-primary"> · {change === 0 ? "no change" : `now ${signed(change)}`}</span>}
    </p>
  );
}

function Fact({ label, value }: { label: string; value: ReactNode }) {
  return (
    <div>
      <dt className="text-[11px] font-medium uppercase tracking-wide text-text-secondary">{label}</dt>
      <dd className="mt-0.5 text-[14px] font-medium text-text-primary">{value}</dd>
    </div>
  );
}

const TONE: Record<Finding["tone"], string> = {
  good: "bg-success-50 text-success-600",
  warn: "bg-warning-50 text-warning-600",
  bad: "bg-critical-50 text-critical-600",
};

function FindingBadge({ finding }: { finding: Finding | null }) {
  if (!finding) return null;
  return (
    <span role="status" className={clsx("mt-1.5 inline-flex self-start rounded-full px-2.5 py-0.5 text-[12px] font-semibold", TONE[finding.tone])}>
      {finding.text}
    </span>
  );
}

function NumberField({
  id,
  label,
  unit,
  value,
  onChange,
  finding,
  placeholder,
  readOnly,
  children,
  earlier,
}: {
  id: string;
  label: string;
  unit?: string;
  value: string;
  onChange?: (value: string) => void;
  finding?: Finding | null;
  placeholder?: string;
  readOnly?: boolean;
  children?: ReactNode;
  earlier?: ReactNode;
}) {
  return (
    <div className="flex flex-col">
      <label htmlFor={id} className="mb-1.5 text-[13px] font-medium text-text-primary">
        {label}
      </label>
      <div className="flex gap-2">
        <div className="relative flex-1">
          <input
            id={id}
            inputMode="decimal"
            value={value}
            readOnly={readOnly}
            placeholder={placeholder ?? "Not measured"}
            onChange={(e) => onChange?.(e.target.value.replace(/[^0-9.,/]/g, ""))}
            className={clsx(
              "h-11 w-full rounded-lg border border-border-strong px-3 text-[15px] tabular-nums text-text-primary outline-none focus:border-brand-400 focus:ring-2 focus:ring-brand-100",
              readOnly ? "bg-surface-sunken" : "bg-surface-raised",
              unit && "pr-16",
            )}
          />
          {unit && (
            <span className="pointer-events-none absolute inset-y-0 right-3 my-auto flex items-center text-[12.5px] text-text-secondary">
              {unit}
            </span>
          )}
        </div>
        {children}
      </div>
      <FindingBadge finding={finding ?? null} />
      {earlier}
    </div>
  );
}

function Section({ icon: Icon, title, children, hint }: { icon: typeof HeartPulse; title: string; hint?: string; children: ReactNode }) {
  return (
    <Card className="p-5">
      <h2 className="flex items-center gap-2 text-[15px] font-semibold text-text-primary">
        <Icon className="size-4 text-brand-600" aria-hidden />
        {title}
      </h2>
      {hint && <p className="mt-0.5 text-[13px] text-text-secondary">{hint}</p>}
      <div className="mt-4">{children}</div>
    </Card>
  );
}

function VitalsForm({
  visit,
  previous,
  onSaved,
}: {
  visit: VisitLookup;
  previous: TriageAssessment | null;
  onSaved: (saved: SavedReading) => void;
}) {
  const queryClient = useQueryClient();
  // Retaking vitals: the allergies and pregnancy test carry over from the earlier reading.
  const earlierPregnancy = previous?.additionalObservations?.pregnancyTest;
  const carriedPregnancy = isPregnancyResult(earlierPregnancy) ? earlierPregnancy : null;
  const [form, setForm] = useState<FormState>({
    ...EMPTY,
    refer: visit.consultationRoomId ? "YES" : "",
    roomId: visit.consultationRoomId ?? "",
    allergies: previous?.allergyStatus ? ALLERGY_FROM_STATUS[previous.allergyStatus] : "",
    allergyList: previous?.allergyStatus === "KNOWN" ? previous.allergies ?? "" : "",
    headCircumferenceClinicallyIndicated: previous?.additionalObservations?.headCircumferenceClinicallyIndicated ?? false,
    pregnancyTest: carriedPregnancy ?? "",
    pregnancyWeeks:
      carriedPregnancy === "POSITIVE" && previous?.additionalObservations?.pregnancyWeeks != null
        ? String(previous.additionalObservations.pregnancyWeeks)
        : "",
  });
  const earlierAt = previous ? timeFormat.format(new Date(previous.observedAt)) : "";
  const was = (before: number | null | undefined, now: number, unit: string) =>
    previous ? <EarlierValue at={earlierAt} before={before} now={now} unit={unit} /> : undefined;
  const [idempotencyKey] = useState(generateUUID);
  const [confirmUnusual, setConfirmUnusual] = useState(false);
  const [unusual, setUnusual] = useState<string | null>(null);
  const [showErrors, setShowErrors] = useState(false);
  const set = <K extends keyof FormState>(key: K) => (value: FormState[K]) => setForm((f) => ({ ...f, [key]: value }));

  const age: PatientAge = ageOn(visit.patient.dateOfBirth);
  const show = fieldsFor(age, visit.patient.gender);
  const rooms = useQuery({ queryKey: consultationRoomsKey(visit.facilityId), queryFn: () => listConsultationRooms(visit.facilityId) });

  const tempC = form.temperatureUnit === "F" ? fahrenheitToCelsius(num(form.temperature)) : num(form.temperature);
  const bp = parseBloodPressure(form.bloodPressure);
  const bmi = show.adultMeasures ? bmiOf(num(form.weight), num(form.height)) : null;

  const findings = {
    temperature: temperatureFinding(tempC, age),
    respiration: respirationFinding(num(form.respiration), age),
    pulse: pulseFinding(num(form.pulse), age),
    bloodPressure: bp ? bloodPressureFinding(bp.systolic, bp.diastolic, age) : null,
    glucose: glucoseFinding(num(form.glucose)),
    weight: childWeightFinding(num(form.weight), age),
    bmi: bmi == null ? null : bmiFinding(bmi, age),
    head: show.childGrowth ? headCircumferenceFinding(num(form.headCircumference), age) : null,
    muac: show.childGrowth ? muacFinding(num(form.muac), age) : null,
    urine: urinalysisFinding(form.urinalysis.length),
    rhesus: show.pregnancy ? rhesusFinding(form.rhesus) : null,
  };

  const errors = {
    recapture: previous && !form.recaptureReason ? "Choose why you're taking the vitals again." : undefined,
    bloodPressure:
      show.adultMeasures && form.bloodPressure.trim() && !bp
        ? "Enter it as systolic/diastolic, e.g. 120/80."
        : bp && bp.systolic <= bp.diastolic
          ? "The first number (systolic) must be the higher one."
          : undefined,
    pregnancyTest: show.pregnancy && !form.pregnancyTest ? "Record the pregnancy test: positive, negative or not tested." : undefined,
    pregnancyWeeks:
      form.pregnancyTest === "POSITIVE" && form.pregnancyWeeks.trim() && !(num(form.pregnancyWeeks) >= 1 && num(form.pregnancyWeeks) <= 42)
        ? "Weeks of pregnancy must be between 1 and 42."
        : undefined,
    allergies: !form.allergies ? "Does the patient have allergies?" : form.allergies === "YES" && !form.allergyList.trim() ? "List the allergies." : undefined,
    room: form.refer === "YES" && !form.roomId ? "Choose the consultation room." : undefined,
  };

  const optional = (text: string) => (Number.isFinite(num(text)) ? num(text) : undefined);
  const observations: AdditionalObservations = {
    glucoseMmolL: optional(form.glucose) ?? null,
    weightKg: optional(form.weight) ?? null,
    heightCm: optional(form.height) ?? null,
    headCircumferenceCm: (age.months < 24 || form.headCircumferenceClinicallyIndicated) ? optional(form.headCircumference) ?? null : null,
    headCircumferenceClinicallyIndicated: age.months >= 24 && form.headCircumferenceClinicallyIndicated && Number.isFinite(optional(form.headCircumference)),
    muacCm: show.childGrowth ? optional(form.muac) ?? null : null,
    peakFlowLpm: show.adultMeasures ? optional(form.peakFlow) ?? null : null,
    pregnancyTest: show.pregnancy && form.pregnancyTest ? form.pregnancyTest : null,
    pregnancyWeeks: show.pregnancy && form.pregnancyTest === "POSITIVE" ? optional(form.pregnancyWeeks) ?? null : null,
    haemoglobinGdl: show.pregnancy ? optional(form.haemoglobin) ?? null : null,
    rhesusFactor: show.pregnancy && form.rhesus ? form.rhesus : null,
    urinalysisNote: form.urinalysisNote.trim() || null,
    ...Object.fromEntries(URINALYSIS_ITEMS.map(({ key }) => [key, form.urinalysis.includes(key) ? URINE_ABNORMAL : null])),
  };
  const anyMeasurement =
    Number.isFinite(tempC) || Number.isFinite(num(form.respiration)) || Number.isFinite(num(form.pulse)) || !!bp ||
    Object.entries(observations).some(([, v]) => v != null && v !== "" && v !== false);
  const firstError = !anyMeasurement ? "Enter at least one vital sign." : Object.values(errors).find(Boolean);

  const save = useMutation({
    mutationFn: () =>
      recordVitals(visit.visitId, {
        temperatureCelsius: Number.isFinite(tempC) ? tempC : undefined,
        respiratoryRate: optional(form.respiration),
        pulseRate: optional(form.pulse),
        systolicBp: show.adultMeasures && bp ? bp.systolic : undefined,
        diastolicBp: show.adultMeasures && bp ? bp.diastolic : undefined,
        observations,
        notes: form.notes.trim() || undefined,
        allergyStatus: form.allergies ? ALLERGY_TO_STATUS[form.allergies] : undefined,
        allergies: form.allergies === "YES" ? form.allergyList.trim() : undefined,
        consultationRoomId: form.refer === "YES" ? form.roomId : undefined,
        idempotencyKey,
        confirmOutOfRange: confirmUnusual,
        recaptureReason: previous && form.recaptureReason ? form.recaptureReason : undefined,
      }),
    onSuccess: (reading) => {
      void queryClient.invalidateQueries({ queryKey: ["visit-vitals", visit.visitId] });
      void queryClient.invalidateQueries({ queryKey: ["triage-history", visit.visitId] });
      void queryClient.invalidateQueries({ queryKey: ["triage-latest", visit.visitId] });
      void queryClient.invalidateQueries({ queryKey: ["patient-vitals-history"] });
      void queryClient.invalidateQueries({ queryKey: ["visits"] });
      onSaved({
        reading,
        previous,
        visit,
        roomName: form.refer === "YES" ? rooms.data?.find((r) => r.id === form.roomId)?.name ?? null : null,
      });
    },
    onError: (error) => {
      const message = error instanceof ApiError ? error.message : "";
      if (message.startsWith("Confirm these unusual measurements")) setUnusual(message.replace("Confirm these unusual measurements before saving: ", ""));
      // Someone else took them while this form was open: show their reading and ask why.
      if (message.startsWith("Vitals were already taken")) void queryClient.invalidateQueries({ queryKey: ["visit-vitals", visit.visitId] });
    },
  });

  return (
    <>
      {previous && (
        <Section
          icon={History}
          title="Taking the vitals again"
          hint={`The reading from ${earlierAt} stays on the record. Each field below shows its earlier value, so you can see what changed.`}
        >
          <ChoiceChips
            label="Why are you taking them again?"
            required
            options={RECAPTURE_OPTIONS}
            value={form.recaptureReason}
            onChange={set("recaptureReason")}
            error={showErrors ? errors.recapture : undefined}
          />
        </Section>
      )}
      <Section
        icon={HeartPulse}
        title={previous ? "New reading" : "Vitals"}
        hint="Each value is checked against the patient's age as you type. Leave anything not measured blank."
      >
        <div className="grid gap-x-5 gap-y-5 sm:grid-cols-2 lg:grid-cols-3">
          <NumberField
            id="vt-temperature"
            label="Body temperature"
            unit={form.temperatureUnit === "C" ? "°C" : "°F"}
            value={form.temperature}
            onChange={set("temperature")}
            finding={findings.temperature}
            earlier={was(previous?.temperatureCelsius, tempC, "°C")}
          >
            <select
              aria-label="Temperature unit"
              value={form.temperatureUnit}
              onChange={(e) => set("temperatureUnit")(e.target.value as "C" | "F")}
              className="h-11 rounded-lg border border-border-strong bg-surface-raised px-2 text-[14px] text-text-primary"
            >
              <option value="C">°C</option>
              <option value="F">°F</option>
            </select>
          </NumberField>
          <NumberField id="vt-respiration" label="Respiration rate" unit="breaths/min" value={form.respiration} onChange={set("respiration")} finding={findings.respiration} earlier={was(previous?.respiratoryRate, num(form.respiration), "breaths/min")} />
          <NumberField id="vt-pulse" label="Pulse rate" unit="bpm" value={form.pulse} onChange={set("pulse")} finding={findings.pulse} earlier={was(previous?.heartRate, num(form.pulse), "bpm")} />
          {show.adultMeasures && (
            <div>
              <NumberField
                id="vt-bp"
                label="Blood pressure"
                unit="mmHg"
                placeholder="Systolic/diastolic, e.g. 120/80"
                value={form.bloodPressure}
                onChange={set("bloodPressure")}
                finding={findings.bloodPressure}
                earlier={
                  previous && bpText(previous) ? (
                    <p className="mt-1 text-[12px] text-text-secondary">
                      At {earlierAt}: <span className="tabular-nums">{bpText(previous)} mmHg</span>
                      {bp && previous.systolicBp != null && previous.diastolicBp != null && (
                        <span className="font-medium text-text-primary">
                          {" "}
                          · now {signed(bp.systolic - previous.systolicBp)}/{signed(bp.diastolic - previous.diastolicBp)}
                        </span>
                      )}
                    </p>
                  ) : undefined
                }
              />
              {(showErrors || form.bloodPressure.includes("/")) && errors.bloodPressure && (
                <p className="mt-1 text-[12.5px] text-critical-600">{errors.bloodPressure}</p>
              )}
            </div>
          )}
          <NumberField id="vt-glucose" label="Blood glucose" unit="mmol/L" value={form.glucose} onChange={set("glucose")} finding={findings.glucose} earlier={was(previous?.additionalObservations?.glucoseMmolL, num(form.glucose), "mmol/L")} />
          <NumberField id="vt-weight" label="Body weight" unit="kg" value={form.weight} onChange={set("weight")} finding={findings.weight} earlier={was(previous?.additionalObservations?.weightKg, num(form.weight), "kg")} />
          <NumberField id="vt-height" label="Height" unit="cm" value={form.height} onChange={set("height")} earlier={was(previous?.additionalObservations?.heightCm, num(form.height), "cm")} />
          {show.adultMeasures && (
            <NumberField id="vt-bmi" label="Body mass index" unit="kg/m²" value={bmi == null ? "" : String(bmi)} readOnly placeholder="From weight and height" finding={findings.bmi} />
          )}
          {show.adultMeasures && <NumberField id="vt-peak-flow" label="Peak flow" unit="L/min" value={form.peakFlow} onChange={set("peakFlow")} earlier={was(previous?.additionalObservations?.peakFlowLpm, num(form.peakFlow), "L/min")} />}
          {age.months >= 24 && (
            <label className="flex items-start gap-2 text-[13px] text-text-secondary">
              <input type="checkbox" checked={form.headCircumferenceClinicallyIndicated} onChange={(e) => set("headCircumferenceClinicallyIndicated")(e.target.checked)} className="mt-0.5 size-4" />
              Head circumference is clinically indicated
            </label>
          )}
          {(age.months < 24 || form.headCircumferenceClinicallyIndicated) && (
            <div>
              <NumberField id="vt-head" label="Head circumference" unit="cm" value={form.headCircumference} onChange={set("headCircumference")} finding={findings.head} earlier={was(previous?.additionalObservations?.headCircumferenceCm, num(form.headCircumference), "cm")} />
              <p className="mt-1 text-[12px] text-text-secondary">{age.months < 24 ? "Routine measurement for children under 24 months." : "Recorded because it was marked clinically indicated."}</p>
            </div>
          )}
          {show.childGrowth && (
            <NumberField id="vt-muac" label="MUAC (mid-upper arm)" unit="cm" value={form.muac} onChange={set("muac")} finding={findings.muac} earlier={was(previous?.additionalObservations?.muacCm, num(form.muac), "cm")} />
          )}
        </div>

        <div className="mt-6 border-t border-border-subtle pt-5">
          <p id="vt-urinalysis-label" className="text-[13px] font-medium text-text-primary">
            Urinalysis <span className="font-normal text-text-secondary">— tick anything abnormal</span>
          </p>
          <div role="group" aria-labelledby="vt-urinalysis-label" className="mt-2 flex flex-wrap gap-2">
            {URINALYSIS_ITEMS.map(({ key, label }) => {
              const ticked = form.urinalysis.includes(key);
              return (
                <label
                  key={key}
                  className={clsx(
                    "flex cursor-pointer items-center gap-2 rounded-lg border px-3 py-2 text-[13.5px]",
                    ticked ? "border-critical-500/50 bg-critical-50 text-critical-600" : "border-border-strong bg-surface-raised text-text-primary",
                  )}
                >
                  <input
                    type="checkbox"
                    checked={ticked}
                    onChange={() =>
                      set("urinalysis")(ticked ? form.urinalysis.filter((k) => k !== key) : [...form.urinalysis, key])
                    }
                    className="size-4"
                  />
                  {label}
                </label>
              );
            })}
          </div>
          <FindingBadge finding={findings.urine} />
          <input
            aria-label="Urinalysis note"
            value={form.urinalysisNote}
            onChange={(e) => set("urinalysisNote")(e.target.value)}
            maxLength={500}
            placeholder="Urinalysis note (optional)"
            className="mt-3 h-11 w-full rounded-lg border border-border-strong bg-surface-raised px-3 text-[14px] text-text-primary outline-none focus:border-brand-400 focus:ring-2 focus:ring-brand-100"
          />
        </div>

        {show.pregnancy && (
          <div className="mt-6 grid gap-x-5 gap-y-5 border-t border-border-subtle pt-5 sm:grid-cols-2 lg:grid-cols-3">
            <ChoiceChips
              label="Pregnancy test"
              required
              size="sm"
              options={PREGNANCY_OPTIONS}
              value={form.pregnancyTest}
              onChange={(value) => setForm((f) => ({ ...f, pregnancyTest: value, pregnancyWeeks: value === "POSITIVE" ? f.pregnancyWeeks : "" }))}
              hint={previous && carriedPregnancy ? `Carried over from ${earlierAt}` : undefined}
              error={showErrors ? errors.pregnancyTest : undefined}
            />
            {form.pregnancyTest === "POSITIVE" && (
              <div>
                <NumberField id="vt-weeks" label="Weeks of pregnancy" unit="weeks" value={form.pregnancyWeeks} onChange={set("pregnancyWeeks")} />
                {errors.pregnancyWeeks && <p className="mt-1 text-[12.5px] text-critical-600">{errors.pregnancyWeeks}</p>}
              </div>
            )}
            <NumberField id="vt-hb" label="HB test" unit="g/dL" value={form.haemoglobin} onChange={set("haemoglobin")} earlier={was(previous?.additionalObservations?.haemoglobinGdl, num(form.haemoglobin), "g/dL")} />
            <div>
              <ChoiceChips
                label="Rhesus factor"
                size="sm"
                options={[
                  { value: "POSITIVE", label: "Positive" },
                  { value: "NEGATIVE", label: "Negative" },
                  { value: "NOT_DONE", label: "Not tested" },
                ]}
                value={form.rhesus}
                onChange={set("rhesus")}
              />
              <FindingBadge finding={findings.rhesus} />
            </div>
          </div>
        )}

        <div className="mt-6 border-t border-border-subtle pt-5">
          <label htmlFor="vt-notes" className="mb-1.5 block text-[13px] font-medium text-text-primary">
            Vital notes
          </label>
          <textarea
            id="vt-notes"
            rows={3}
            maxLength={2000}
            value={form.notes}
            onChange={(e) => set("notes")(e.target.value)}
            placeholder="Anything the clinician should know"
            className="w-full rounded-lg border border-border-strong bg-surface-raised px-3 py-2.5 text-[14px] text-text-primary outline-none focus:border-brand-400 focus:ring-2 focus:ring-brand-100"
          />
        </div>
      </Section>

      <Section
        icon={AlertTriangle}
        title="Allergies"
        hint={previous?.allergyStatus ? `Carried over from ${earlierAt} — change it if anything is different.` : undefined}
      >
        <ChoiceChips
          label="Does the patient have allergies?"
          required
          options={[
            { value: "YES", label: "Yes" },
            { value: "NO", label: "No" },
            { value: "UNKNOWN", label: "Unknown" },
          ]}
          value={form.allergies}
          onChange={set("allergies")}
          error={showErrors && !form.allergies ? errors.allergies : undefined}
        />
        {form.allergies === "YES" && (
          <div className="mt-3">
            <label htmlFor="vt-allergies" className="mb-1.5 block text-[13px] font-medium text-text-primary">
              Allergies <span className="text-danger-500">*</span>
            </label>
            <input
              id="vt-allergies"
              value={form.allergyList}
              maxLength={1000}
              onChange={(e) => set("allergyList")(e.target.value)}
              placeholder="e.g. Penicillin – rash; peanuts"
              className="h-11 w-full rounded-lg border border-border-strong bg-surface-raised px-3 text-[14px] text-text-primary outline-none focus:border-brand-400 focus:ring-2 focus:ring-brand-100"
            />
            {showErrors && errors.allergies && <p className="mt-1 text-[12.5px] text-critical-600">{errors.allergies}</p>}
          </div>
        )}
      </Section>

      <Section icon={DoorOpen} title="Refer patient to consultation room">
        <ChoiceChips
          label="Send the patient on to a consultation room?"
          options={[
            { value: "YES", label: "Yes" },
            { value: "NO", label: "No" },
          ]}
          value={form.refer}
          onChange={set("refer")}
        />
        {form.refer === "YES" && (
          <div className="mt-3 max-w-md">
            {rooms.isLoading ? (
              <p className="text-[13px] text-text-secondary">Loading rooms…</p>
            ) : (rooms.data ?? []).length === 0 ? (
              <p className="rounded-lg bg-warning-50 px-3 py-2 text-[13px] text-text-primary">
                No consultation rooms are set up for {visit.facilityName}. An administrator adds them in Settings → Consultation rooms.
              </p>
            ) : (
              <Select
                label="Consultation room"
                required
                placeholder="Select"
                options={(rooms.data ?? []).map((r) => ({ value: r.id, label: r.description ? `${r.name} — ${r.description}` : r.name }))}
                value={form.roomId}
                onChange={(e) => set("roomId")(e.target.value)}
                error={showErrors ? errors.room : undefined}
              />
            )}
          </div>
        )}
      </Section>

      {unusual && (
        <div role="alert" className="rounded-2xl border border-warning-500/40 bg-warning-50 p-4 text-[13.5px] text-text-primary">
          <p className="font-semibold">Check these unusual values</p>
          <p className="mt-0.5 text-text-secondary">{unusual}</p>
          <label className="mt-3 flex cursor-pointer items-center gap-2.5 font-medium">
            <input type="checkbox" checked={confirmUnusual} onChange={(e) => setConfirmUnusual(e.target.checked)} className="size-4" />
            I've re-checked them; they are correct
          </label>
        </div>
      )}
      {save.isError && !unusual && (
        <p role="alert" className="rounded-xl bg-critical-50 px-4 py-3 text-[13.5px] text-critical-600">
          {save.error instanceof ApiError ? save.error.message : "The vitals couldn't be saved. Try again."}
        </p>
      )}

      <div className="flex flex-wrap items-center justify-end gap-3 pb-6">
        {showErrors && firstError && (
          <p role="alert" className="text-[13px] text-critical-600">
            {firstError}
          </p>
        )}
        <Button
          size="lg"
          loading={save.isPending}
          disabled={!!unusual && !confirmUnusual}
          icon={<HeartPulse className="size-4" aria-hidden />}
          onClick={() => {
            setShowErrors(true);
            if (!firstError) save.mutate();
          }}
        >
          {previous ? "Save new reading" : "Save vitals"}
        </Button>
      </div>
    </>
  );
}

function SavedCard({
  saved,
  onNext,
  backToConsultation,
  backToCare,
}: {
  saved: SavedReading;
  onNext: () => void;
  backToConsultation: boolean;
  backToCare: boolean;
}) {
  const { visit, roomName, reading, previous } = saved;
  // A recapture: what changed since the earlier reading.
  const changes = previous
    ? [
        ...COMPARED.flatMap(({ label, unit, get }) => {
          const before = get(previous), after = get(reading);
          return before != null && after != null ? [{ label, before: `${before}`, after: `${after}`, unit, diff: round1(after - before) }] : [];
        }),
        ...(bpText(previous) && bpText(reading)
          ? [{ label: "Blood pressure", before: bpText(previous)!, after: bpText(reading)!, unit: "mmHg", diff: null as number | null }]
          : []),
      ]
    : [];
  return (
    <Card className="flex flex-col items-center gap-2 p-8 text-center" role="status">
      <CheckCircle2 className="size-8 text-success-600" aria-hidden />
      <h2 className="text-[18px] font-semibold text-text-primary">{reading.recaptureReason ? "Vitals recaptured" : "Vitals saved"}</h2>
      <p className="text-[14px] text-text-secondary">
        {visit.patient.firstName} {visit.patient.lastName} · <span className="font-mono">{visit.visitNumber}</span>
      </p>
      {roomName && (
        <p className="mt-2 flex items-center gap-2 rounded-xl bg-surface-sunken px-4 py-2.5 text-[14px] text-text-primary">
          <DoorOpen className="size-4 text-brand-600" aria-hidden /> Next: <span className="font-semibold">{roomName}</span>
        </p>
      )}
      {previous && changes.length > 0 && (
        <div className="mt-3 w-full max-w-md rounded-xl border border-border-subtle bg-surface-sunken/40 p-4 text-left">
          <p className="text-[11px] font-medium uppercase tracking-wide text-text-secondary">
            Since {timeFormat.format(new Date(previous.observedAt))}
            {reading.recaptureReason ? ` · ${RECAPTURE_REASON_LABEL[reading.recaptureReason]}` : ""}
          </p>
          <ul className="mt-2 flex flex-col gap-1.5">
            {changes.map((c) => (
              <li key={c.label} className="flex items-baseline justify-between gap-3 text-[13.5px]">
                <span className="text-text-secondary">{c.label}</span>
                <span className="tabular-nums text-text-primary">
                  {c.before} → <strong>{c.after}</strong> {c.unit}
                  {c.diff != null && c.diff !== 0 && <span className="ml-1.5 text-[12px] text-text-secondary">({signed(c.diff)})</span>}
                </span>
              </li>
            ))}
          </ul>
        </div>
      )}
      <div className="mt-4 flex flex-wrap justify-center gap-2">
        {backToCare && (
          <Link
            to={`/app/clinical/patient-care?visitId=${visit.visitId}&tab=vitals`}
            className="inline-flex h-11 items-center gap-2 rounded-lg border border-border-strong px-4 text-[14px] font-medium text-text-primary hover:bg-surface-sunken"
          >
            <ArrowLeft className="size-4" aria-hidden /> Back to patient care
          </Link>
        )}
        {backToConsultation && (
          <Link
            to={`/app/patients/${visit.patient.id}?visitId=${visit.visitId}&tab=consultation`}
            className="inline-flex h-11 items-center gap-2 rounded-lg border border-border-strong px-4 text-[14px] font-medium text-text-primary hover:bg-surface-sunken"
          >
            <ArrowLeft className="size-4" aria-hidden /> Back to consultation
          </Link>
        )}
        <Link
          to={`/app/patients/${visit.patient.id}?tab=vitals`}
          className="inline-flex h-11 items-center gap-2 rounded-lg border border-border-strong px-4 text-[14px] font-medium text-text-primary hover:bg-surface-sunken"
        >
          <UserRound className="size-4" aria-hidden /> Patient record
        </Link>
        <Button icon={<HeartPulse className="size-4" aria-hidden />} onClick={onNext}>
          Next patient
        </Button>
      </div>
    </Card>
  );
}
