import { useEffect, useMemo, useRef, useState, type ReactNode } from "react";
import { useNavigate, useSearchParams } from "react-router-dom";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { motion } from "framer-motion";
import clsx from "clsx";
import {
  ArrowRight,
  CheckCircle2,
  CircleAlert,
  IdCard,
  Loader2,
  MessageSquareText,
  Pill,
  Printer,
  RotateCcw,
  Search,
  Siren,
  Ticket,
  UserRoundCheck,
  UserRoundPlus,
  X,
} from "lucide-react";
import { createManualToken, getQueuePatient, searchQueuePatients, type ManualTokenKind, type QueueEntry, type QueuePatientMatch, type VisitReason } from "@/shared/api/queue";
import type { Patient } from "@/shared/api/patients";
import { defaultFacilityId, getFacilities } from "@/shared/api/facilities";
import type { ServiceStream } from "@/shared/api/visits";
import { ApiError } from "@/shared/api/client";
import { Card } from "@/shared/components/Card";
import { Button } from "@/shared/components/Button";
import { Input } from "@/shared/components/Input";
import { PageHeader } from "@/shared/components/PageHeader";
import { Switch } from "@/shared/components/Switch";
import { printQueueTicket } from "@/shared/lib/printTicket";
import { useServiceStreams } from "@/shared/lib/useServiceStreams";
import {
  PHARMACY_LETTER,
  VISIT_REASONS,
  isSaMobileNumber,
  parseSaIdNumber,
} from "@/shared/lib/queueStreams";

type Registered = "yes" | "no";
type ManualTokenPatient = Pick<Patient, "id" | "mpiNumber" | "firstName" | "lastName" | "dateOfBirth" | "gender" | "idNumber"> & {
  contactNumber?: string | null;
  archived?: boolean;
};

function patientContactNumber(patient: ManualTokenPatient | QueuePatientMatch): string | null {
  return "contactNumber" in patient ? patient.contactNumber ?? null : null;
}

const KIND_OPTIONS: Array<{ value: ManualTokenKind; label: string; hint: string; icon: ReactNode }> = [
  { value: "STANDARD", label: "Standard", hint: "Joins the stream's queue", icon: <Ticket className="size-4" aria-hidden /> },
  { value: "EMERGENCY", label: "Emergency", hint: "Called before everyone else", icon: <Siren className="size-4" aria-hidden /> },
  { value: "PHARMACY", label: "Pharmacy", hint: "Medicine collection only", icon: <Pill className="size-4" aria-hidden /> },
];

const dateFormat = new Intl.DateTimeFormat("en-ZA", { day: "numeric", month: "short", year: "numeric" });

function formatDate(iso: string): string {
  return dateFormat.format(new Date(`${iso}T00:00:00`));
}

function ageFrom(iso: string): number {
  const birth = new Date(`${iso}T00:00:00`);
  const today = new Date();
  let age = today.getFullYear() - birth.getFullYear();
  if (today < new Date(today.getFullYear(), birth.getMonth(), birth.getDate())) age -= 1;
  return age;
}

function sexLabel(gender: string | null | undefined): string {
  return gender === "MALE" ? "Male" : gender === "FEMALE" ? "Female" : gender === "OTHER" ? "Other" : "";
}

function smsOutcome(entry: QueueEntry): { tone: "ok" | "warn" | "error"; text: string } | null {
  const intake = entry.intake;
  if (!intake?.smsStatus) return null;
  if (intake.smsStatus === "SENT") return { tone: "ok", text: `Token SMS accepted for sending to ${intake.smsMobileNumber}.` };
  if (intake.smsStatus === "NOT_CONFIGURED") {
    return { tone: "warn", text: `SMS not sent: ask your administrator to enable SMS in Settings. ${intake.smsMobileNumber} is saved on the token.` };
  }
  return { tone: "error", text: `The SMS to ${intake.smsMobileNumber} could not be confirmed. Give the patient the printed ticket.` };
}

// Numbered section heading for the form's three steps.
function Step({ number, title, children }: { number: number; title: string; children: ReactNode }) {
  return (
    <section className="flex flex-col gap-4">
      <h2 className="flex items-center gap-2.5 text-[15px] font-semibold text-text-primary">
        <span className="flex size-6 items-center justify-center rounded-full bg-brand-500/15 text-[12.5px] font-semibold text-text-accent">
          {number}
        </span>
        {title}
      </h2>
      {children}
    </section>
  );
}

// A big two- or three-way choice button, used for "registered?" and token type.
function ChoiceButton({
  selected,
  disabled,
  onClick,
  icon,
  label,
  hint,
  tone = "brand",
}: {
  selected: boolean;
  disabled?: boolean;
  onClick: () => void;
  icon: ReactNode;
  label: string;
  hint?: string;
  tone?: "brand" | "danger" | "info";
}) {
  const selectedTone = {
    brand: "border-brand-500 bg-brand-500/10 text-text-accent ring-1 ring-brand-500",
    danger: "border-critical-500 bg-critical-50 text-critical-600 ring-1 ring-critical-500",
    info: "border-brand-500 bg-brand-500/10 text-text-accent ring-1 ring-brand-500",
  }[tone];
  return (
    <button
      type="button"
      aria-pressed={selected}
      disabled={disabled}
      onClick={onClick}
      className={clsx(
        "flex min-h-[64px] flex-1 items-start gap-3 rounded-xl border px-4 py-3 text-left transition-colors duration-150",
        "focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-brand-400",
        selected ? selectedTone : "border-border-strong bg-surface-raised text-text-primary hover:bg-surface-sunken",
        disabled && "cursor-not-allowed opacity-50 hover:bg-surface-raised",
      )}
    >
      <span className="mt-0.5">{icon}</span>
      <span className="flex flex-col">
        <span className="text-[14px] font-semibold">{label}</span>
        {hint && <span className={clsx("text-[12.5px]", selected ? "opacity-80" : "text-text-secondary")}>{hint}</span>}
      </span>
    </button>
  );
}

function PatientCard({ patient, onClear }: { patient: ManualTokenPatient; onClear?: () => void }) {
  return (
    <div className="flex items-center justify-between gap-3 rounded-xl border border-brand-500/40 bg-brand-500/10 px-4 py-3">
      <div className="flex items-center gap-3">
        <span className="flex size-9 items-center justify-center rounded-full bg-success-500 text-white">
          <UserRoundCheck className="size-4.5" aria-hidden />
        </span>
        <div>
          <p className="text-[14.5px] font-semibold text-text-primary">
            {patient.firstName} {patient.lastName}
          </p>
          <p className="text-[12.5px] text-text-secondary">
            <span className="font-mono">{patient.mpiNumber}</span> · Born {formatDate(patient.dateOfBirth)} (
            {ageFrom(patient.dateOfBirth)}) · {sexLabel(patient.gender)}
          </p>
        </div>
      </div>
      {onClear && (
        <Button variant="secondary" size="md" onClick={onClear}>
          Change
        </Button>
      )}
    </div>
  );
}

export function ManualTokenPage() {
  const navigate = useNavigate();
  const queryClient = useQueryClient();

  const [facilityId, setFacilityId] = useState("");
  const [registered, setRegistered] = useState<Registered>("yes");
  // Registered patient lookup
  const [mpiInput, setMpiInput] = useState("");
  const [mpiQuery, setMpiQuery] = useState("");
  const [patient, setPatient] = useState<ManualTokenPatient | null>(null);
  // Walk-in
  const [firstName, setFirstName] = useState("");
  const [lastName, setLastName] = useState("");
  const [idNumber, setIdNumber] = useState("");
  const [noSaId, setNoSaId] = useState(false);
  const [dateOfBirth, setDateOfBirth] = useState("");
  // Token
  const [kind, setKind] = useState<ManualTokenKind>("STANDARD");
  const [stream, setStream] = useState<ServiceStream | "">("");
  const streams = useServiceStreams();
  const [reason, setReason] = useState<VisitReason | "">("");
  const [smsEnabled, setSmsEnabled] = useState(false);
  const [mobile, setMobile] = useState("");
  const [showErrors, setShowErrors] = useState(false);
  const [formError, setFormError] = useState<string | null>(null);
  const [created, setCreated] = useState<QueueEntry | null>(null);
  const [recent, setRecent] = useState<QueueEntry[]>([]);
  // On a phone the result card sits below the long form: bring it into view.
  const resultRef = useRef<HTMLDivElement>(null);
  useEffect(() => {
    if (created) resultRef.current?.scrollIntoView({ behavior: "smooth", block: "nearest" });
  }, [created]);

  const facilitiesQuery = useQuery({ queryKey: ["facilities"], queryFn: getFacilities });
  // Tokens are issued at a clinic; a pharmacy token is routed to the pharmacy by the server.
  const clinics = useMemo(
    () => (facilitiesQuery.data ?? []).filter((facility) => facility.type !== "PHARMACY"),
    [facilitiesQuery.data],
  );
  useEffect(() => {
    const preferred = defaultFacilityId(clinics);
    if (!facilityId && preferred) setFacilityId(preferred);
  }, [facilityId, clinics]);

  // Opened from Add New Patient's search ("Issue token"): that patient is
  // already chosen.
  const [searchParams] = useSearchParams();
  const presetPatientId = searchParams.get("patientId");
  const presetQuery = useQuery({
    queryKey: ["queue-patient", presetPatientId],
    queryFn: () => getQueuePatient(presetPatientId as string),
    enabled: !!presetPatientId,
  });
  const presetApplied = useRef(false);
  useEffect(() => {
    if (!presetQuery.data || presetApplied.current || presetQuery.data.archived) return;
    presetApplied.current = true;
    setRegistered("yes");
    selectPatient(presetQuery.data);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [presetQuery.data]);

  // MPI lookup, debounced. Also matches an ID number or a name, which helps
  // when the patient doesn't have their MPI card with them.
  useEffect(() => {
    const timeout = setTimeout(() => setMpiQuery(mpiInput.trim()), 300);
    return () => clearTimeout(timeout);
  }, [mpiInput]);
  const lookupQuery = useQuery({
    queryKey: ["manual-token-lookup", mpiQuery],
    queryFn: () => searchQueuePatients(mpiQuery),
    enabled: registered === "yes" && !patient && mpiQuery.length >= 3,
  });
  const matches = (lookupQuery.data ?? []).filter((p) => !p.archived).slice(0, 5);
  // An exact MPI match is picked straight away — only while looking up a
  // registered patient, and only for what is in the box right now (so
  // "Change" or switching to a walk-in doesn't pick the old match again).
  useEffect(() => {
    if (registered !== "yes" || patient || !lookupQuery.data || !mpiQuery) return;
    if (mpiInput.trim().toLowerCase() !== mpiQuery.toLowerCase()) return;
    const exact = lookupQuery.data.find((p) => !p.archived && p.mpiNumber.toLowerCase() === mpiQuery.toLowerCase());
    if (exact) selectPatient(exact);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [lookupQuery.data, mpiQuery, patient, registered]);

  // Walk-in ID number: details from the number itself, and whether it already
  // belongs to a registered patient.
  const cleanId = idNumber.replace(/\s/g, "");
  const idDetails = cleanId.length === 13 ? parseSaIdNumber(cleanId) : null;
  const idInvalid = cleanId.length > 0 && (cleanId.length !== 13 || !idDetails);
  const existingQuery = useQuery({
    queryKey: ["manual-token-id-owner", cleanId],
    queryFn: () => searchQueuePatients(cleanId),
    enabled: registered === "no" && !noSaId && !!idDetails,
  });
  const existingOwner = (existingQuery.data ?? []).find((p) => p.idNumber === cleanId) ?? null;

  // The SMS number is pre-filled from the chosen patient's record. It must never
  // follow the desk to a different person, so it is cleared whenever that
  // patient is no longer the one the token is for (unless staff typed their own).
  function selectPatient(found: ManualTokenPatient | QueuePatientMatch) {
    setPatient(found);
    setMpiInput(found.mpiNumber);
    const contactNumber = patientContactNumber(found);
    if ((!mobile || mobile === patient?.contactNumber) && contactNumber) setMobile(contactNumber);
  }

  function clearPatient() {
    if (patient && mobile === patient.contactNumber) setMobile("");
    setPatient(null);
    setMpiInput("");
    setMpiQuery("");
  }

  function switchToRegistered(found: ManualTokenPatient | QueuePatientMatch) {
    setRegistered("yes");
    selectPatient(found);
  }

  function chooseKind(next: ManualTokenKind) {
    setKind(next);
    if (next === "PHARMACY") {
      setReason("MEDICATION_COLLECTION");
      if (!stream) setStream("CHRONIC_CARE");
    }
  }

  function chooseRegistered(next: Registered) {
    if (next === registered) return;
    setRegistered(next);
    setFormError(null);
    if (next === "no") {
      // A walk-in is a different person from any patient looked up a moment ago.
      clearPatient();
    }
  }

  // Everything that still stops the token being created, first problem first.
  const problems: string[] = [];
  if (!facilityId) problems.push("Choose the clinic.");
  if (registered === "yes") {
    if (!patient) problems.push("Find the patient by their MPI number.");
  } else {
    if (!firstName.trim() || !lastName.trim()) problems.push("Enter the patient's first name and surname.");
    if (!noSaId && !idDetails) problems.push("Enter a valid 13-digit SA ID number, or tick “No SA ID number”.");
    if (existingOwner) problems.push("This ID number is already registered — use the registered patient.");
  }
  if (!stream) problems.push("Choose the stream.");
  if (!reason) problems.push("Choose the reason for the visit.");
  if (smsEnabled && !isSaMobileNumber(mobile)) problems.push("Enter a valid mobile number for the SMS.");

  const mutation = useMutation({
    mutationFn: () =>
      createManualToken({
        facilityId,
        kind,
        serviceStream: stream as ServiceStream,
        visitReason: reason as VisitReason,
        smsMobileNumber: smsEnabled ? mobile : undefined,
        ...(registered === "yes"
          ? { patientId: patient!.id }
          : {
              firstName: firstName.trim(),
              lastName: lastName.trim(),
              idNumber: noSaId ? undefined : cleanId,
              dateOfBirth: noSaId && dateOfBirth ? dateOfBirth : undefined,
            }),
      }),
    onMutate: () => setFormError(null),
    onSuccess: (entry) => {
      setCreated(entry);
      setRecent((list) => [entry, ...list].slice(0, 6));
      queryClient.invalidateQueries({ queryKey: ["queue"] });
    },
    onError: (error) => {
      setFormError(error instanceof ApiError ? error.message : "Couldn't create the token. Try again.");
    },
  });

  function printTicket(tokenId: string) {
    void printQueueTicket(tokenId).catch(() => setFormError("Couldn't print the ticket. Try again."));
  }

  function submit() {
    setShowErrors(true);
    if (problems.length > 0) return;
    mutation.mutate();
  }

  function resetForm() {
    setRegistered("yes");
    setMpiInput("");
    setMpiQuery("");
    setPatient(null);
    setFirstName("");
    setLastName("");
    setIdNumber("");
    setNoSaId(false);
    setDateOfBirth("");
    setKind("STANDARD");
    setStream("");
    setReason("");
    setSmsEnabled(false);
    setMobile("");
    setShowErrors(false);
    setFormError(null);
    setCreated(null);
    mutation.reset();
  }

  // A walk-in collecting medicine is a stream ticket until they register; then P.
  const previewLetter =
    kind === "PHARMACY" && registered === "yes" ? PHARMACY_LETTER : stream ? streams.letter(stream) : null;
  const previewName =
    registered === "yes"
      ? patient
        ? `${patient.firstName} ${patient.lastName}`
        : "Patient"
      : [firstName.trim(), lastName.trim()].filter(Boolean).join(" ") || "Walk-in";

  return (
    <div>
      <PageHeader
        title="Manual token"
        description="Issue a queue token at the reception desk — for registered patients, and for walk-ins who will register while they wait."
        action={
          clinics.length > 1 ? (
            <select
              value={facilityId}
              onChange={(e) => setFacilityId(e.target.value)}
              aria-label="Clinic"
              className="h-11 appearance-none rounded-lg border border-border-strong bg-surface-raised pl-3.5 pr-10 text-[14px] text-text-primary outline-none focus:border-brand-400 focus:ring-2 focus:ring-brand-100"
            >
              {clinics.map((f) => (
                <option key={f.id} value={f.id}>
                  {f.name}
                </option>
              ))}
            </select>
          ) : undefined
        }
      />

      <div className="grid grid-cols-1 gap-6 lg:grid-cols-[minmax(0,1fr)_340px]">
        <Card className="flex flex-col gap-8 p-6">
          <Step number={1} title="Patient">
            <div className="flex flex-col gap-2">
              <p className="text-[13.5px] font-medium text-text-primary">Is the patient registered at this clinic?</p>
              <div className="flex flex-col gap-2.5 sm:flex-row">
                <ChoiceButton
                  selected={registered === "yes"}
                  onClick={() => chooseRegistered("yes")}
                  icon={<UserRoundCheck className="size-4" aria-hidden />}
                  label="Yes, registered"
                  hint="Find them by MPI number"
                />
                <ChoiceButton
                  selected={registered === "no"}
                  onClick={() => chooseRegistered("no")}
                  icon={<UserRoundPlus className="size-4" aria-hidden />}
                  label="No, not registered"
                  hint="Queues to register first"
                />
              </div>
            </div>

            {registered === "yes" ? (
              patient ? (
                <PatientCard
                  patient={patient}
                  onClear={clearPatient}
                />
              ) : (
                <div className="flex flex-col gap-2">
                  <Input
                    label="MPI number"
                    required
                    value={mpiInput}
                    onChange={(e) => setMpiInput(e.target.value)}
                    placeholder="e.g. MPI-000123"
                    icon={<Search className="size-4" aria-hidden />}
                    hint="You can also type the patient's ID number or name."
                    error={showErrors && !patient ? "Find and select the patient." : undefined}
                    autoComplete="off"
                    autoFocus
                  />
                  {mpiQuery.length >= 3 && (
                    <div className="overflow-hidden rounded-xl border border-border-subtle">
                      {lookupQuery.isFetching && matches.length === 0 ? (
                        <p className="flex items-center gap-2 px-4 py-3 text-[13px] text-text-secondary">
                          <Loader2 className="size-3.5 animate-spin" aria-hidden /> Searching…
                        </p>
                      ) : matches.length === 0 ? (
                        <div className="flex flex-wrap items-center justify-between gap-2 px-4 py-3">
                          <p className="text-[13px] text-text-secondary">No registered patient matches “{mpiQuery}”.</p>
                          <Button variant="secondary" size="md" onClick={() => chooseRegistered("no")}>
                            Issue as not registered
                          </Button>
                        </div>
                      ) : (
                        <ul className="divide-y divide-border-subtle">
                          {matches.map((p) => (
                            <li key={p.id}>
                              <button
                                type="button"
                                onClick={() => selectPatient(p)}
                                className="flex w-full items-center justify-between gap-3 px-4 py-2.5 text-left hover:bg-surface-sunken focus-visible:bg-surface-sunken focus-visible:outline-none"
                              >
                                <span>
                                  <span className="block text-[13.5px] font-medium text-text-primary">
                                    {p.firstName} {p.lastName}
                                  </span>
                                  <span className="block text-[12px] text-text-secondary">
                                    Born {formatDate(p.dateOfBirth)} · {sexLabel(p.gender)}
                                  </span>
                                </span>
                                <span className="font-mono text-[12.5px] text-text-secondary">{p.mpiNumber}</span>
                              </button>
                            </li>
                          ))}
                        </ul>
                      )}
                    </div>
                  )}
                </div>
              )
            ) : (
              <div className="flex flex-col gap-4">
                <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
                  <Input
                    label="First name"
                    required
                    value={firstName}
                    onChange={(e) => setFirstName(e.target.value)}
                    maxLength={100}
                    error={showErrors && !firstName.trim() ? "Required" : undefined}
                    autoFocus
                  />
                  <Input
                    label="Surname"
                    required
                    value={lastName}
                    onChange={(e) => setLastName(e.target.value)}
                    maxLength={100}
                    error={showErrors && !lastName.trim() ? "Required" : undefined}
                  />
                </div>
                {!noSaId ? (
                  <div className="flex flex-col gap-2">
                    <Input
                      label="SA ID number"
                      required
                      inputMode="numeric"
                      value={idNumber}
                      onChange={(e) => setIdNumber(e.target.value.replace(/[^\d\s]/g, "").slice(0, 16))}
                      placeholder="13 digits"
                      icon={<IdCard className="size-4" aria-hidden />}
                      error={
                        idInvalid && (cleanId.length === 13 || showErrors)
                          ? "That is not a valid South African ID number."
                          : showErrors && !cleanId
                            ? "Required, or tick “No SA ID number”."
                            : undefined
                      }
                      autoComplete="off"
                    />
                    {idDetails && (
                      <motion.div
                        initial={{ opacity: 0, y: -4 }}
                        animate={{ opacity: 1, y: 0 }}
                        className="flex flex-wrap gap-2"
                        aria-live="polite"
                      >
                        <span className="rounded-full bg-surface-sunken px-3 py-1 text-[12.5px] text-text-primary">
                          Born {formatDate(idDetails.dateOfBirth)}
                        </span>
                        <span className="rounded-full bg-surface-sunken px-3 py-1 text-[12.5px] text-text-primary">
                          {idDetails.age} years
                        </span>
                        <span className="rounded-full bg-surface-sunken px-3 py-1 text-[12.5px] text-text-primary">
                          {sexLabel(idDetails.gender)}
                        </span>
                      </motion.div>
                    )}
                    {existingOwner && (
                      <div className="flex flex-wrap items-center justify-between gap-3 rounded-xl border border-warning-500/40 bg-warning-50 px-4 py-3">
                        <p className="flex items-start gap-2 text-[13px] text-warning-600">
                          <CircleAlert className="mt-0.5 size-4 shrink-0" aria-hidden />
                          This ID number belongs to {existingOwner.firstName} {existingOwner.lastName} (
                          {existingOwner.mpiNumber}), who is already registered.
                        </p>
                        <Button variant="secondary" size="md" onClick={() => switchToRegistered(existingOwner)}>
                          Use registered patient
                        </Button>
                      </div>
                    )}
                  </div>
                ) : (
                  <Input
                    label="Date of birth"
                    type="date"
                    value={dateOfBirth}
                    max={new Date().toISOString().slice(0, 10)}
                    onChange={(e) => setDateOfBirth(e.target.value)}
                    hint="Optional. Registration will ask for their documents."
                  />
                )}
                <label className="flex items-center gap-2 text-[13px] text-text-secondary">
                  <input
                    type="checkbox"
                    checked={noSaId}
                    onChange={(e) => setNoSaId(e.target.checked)}
                    className="size-4 rounded border-border-strong accent-brand-500"
                  />
                  No SA ID number (foreign national, or no ID yet)
                </label>
              </div>
            )}
          </Step>

          <Step number={2} title="Token">
            <div className="flex flex-col gap-2">
              <p className="text-[13.5px] font-medium text-text-primary">Token type</p>
              <div className="flex flex-col gap-2.5 sm:flex-row">
                {KIND_OPTIONS.map((option) => (
                  <ChoiceButton
                    key={option.value}
                    selected={kind === option.value}
                    onClick={() => chooseKind(option.value)}
                    icon={option.icon}
                    label={option.label}
                    hint={
                      option.value === "PHARMACY" && registered === "no" ? "Registers first, then pharmacy" : option.hint
                    }
                    tone={option.value === "EMERGENCY" ? "danger" : option.value === "PHARMACY" ? "info" : "brand"}
                  />
                ))}
              </div>
            </div>

            <div className="flex flex-col gap-2">
              <p className="text-[13.5px] font-medium text-text-primary">
                Stream <span className="text-danger-500">*</span>
                {kind === "PHARMACY" && (
                  <span className="ml-1.5 font-normal text-text-secondary">— for the record; pharmacy tickets start with P</span>
                )}
              </p>
              <div className="grid grid-cols-1 gap-2.5 sm:grid-cols-2 xl:grid-cols-3" role="radiogroup" aria-label="Stream">
                {streams.active.map((streamInfo) => {
                  const option = { value: streamInfo.code, letter: streamInfo.ticketLetter, label: streamInfo.name, hint: streamInfo.description ?? "" };
                  const selected = stream === option.value;
                  return (
                    <button
                      key={option.value}
                      type="button"
                      role="radio"
                      aria-checked={selected}
                      onClick={() => setStream(option.value)}
                      className={clsx(
                        "flex items-center gap-3 rounded-xl border px-3.5 py-3 text-left transition-colors duration-150",
                        "focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-brand-400",
                        selected
                          ? "border-brand-500 bg-brand-500/10 ring-1 ring-brand-500"
                          : "border-border-strong bg-surface-raised hover:bg-surface-sunken",
                      )}
                    >
                      <span
                        className={clsx(
                          "flex size-9 shrink-0 items-center justify-center rounded-lg font-mono text-[17px] font-bold",
                          selected ? "bg-brand-500 text-white" : "bg-surface-sunken text-text-primary",
                        )}
                      >
                        {option.letter}
                      </span>
                      <span className="flex flex-col">
                        <span className="text-[13.5px] font-semibold text-text-primary">{option.label}</span>
                        <span className="text-[12px] text-text-secondary">{option.hint}</span>
                      </span>
                    </button>
                  );
                })}
              </div>
              {showErrors && !stream && <p className="text-[13px] text-danger-500">Choose the stream.</p>}
            </div>

            <div className="flex flex-col gap-2">
              <p className="text-[13.5px] font-medium text-text-primary">
                Reason for visit <span className="text-danger-500">*</span>
              </p>
              <div className="flex flex-wrap gap-2" role="radiogroup" aria-label="Reason for visit">
                {VISIT_REASONS.map((option) => {
                  const selected = reason === option.value;
                  const locked = kind === "PHARMACY" && option.value !== "MEDICATION_COLLECTION";
                  return (
                    <button
                      key={option.value}
                      type="button"
                      role="radio"
                      aria-checked={selected}
                      disabled={locked}
                      onClick={() => setReason(option.value)}
                      className={clsx(
                        "rounded-full border px-4 py-2 text-[13px] font-medium transition-colors duration-150",
                        "focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-brand-400",
                        selected
                          ? "border-brand-500 bg-brand-500 text-white"
                          : "border-border-strong bg-surface-raised text-text-primary hover:bg-surface-sunken",
                        locked && "cursor-not-allowed opacity-40",
                      )}
                    >
                      {option.label}
                    </button>
                  );
                })}
              </div>
              {showErrors && !reason && <p className="text-[13px] text-danger-500">Choose the reason for the visit.</p>}
            </div>
          </Step>

          <Step number={3} title="Notify">
            <div className="flex flex-col gap-3 rounded-xl border border-border-subtle p-4">
              <label className="flex items-center justify-between gap-3">
                <span className="flex items-center gap-2.5 text-[13.5px] font-medium text-text-primary">
                  <MessageSquareText className="size-4 text-text-secondary" aria-hidden />
                  Send the token number by SMS
                </span>
                <Switch checked={smsEnabled} onChange={setSmsEnabled} label="Send the token number by SMS" />
              </label>
              {smsEnabled && (
                <Input
                  label="Mobile number"
                  required
                  inputMode="tel"
                  value={mobile}
                  onChange={(e) => setMobile(e.target.value)}
                  placeholder="e.g. 082 123 4567"
                  error={
                    mobile && !isSaMobileNumber(mobile)
                      ? "Enter a 10-digit South African mobile number."
                      : showErrors && !mobile
                        ? "Required for the SMS."
                        : undefined
                  }
                  hint={registered === "yes" && patient ? "Pre-filled from the patient record — change it if needed." : undefined}
                />
              )}
            </div>
          </Step>

          {formError && (
            <div role="alert" className="flex items-start gap-2 rounded-xl border border-critical-500/30 bg-critical-50 px-4 py-3 text-[13.5px] text-critical-600">
              <CircleAlert className="mt-0.5 size-4 shrink-0" aria-hidden />
              {formError}
            </div>
          )}
          {showErrors && problems.length > 0 && !formError && (
            <p role="alert" className="text-[13.5px] text-critical-600">
              {problems[0]}
            </p>
          )}

          <div className="flex flex-col-reverse gap-2.5 border-t border-border-subtle pt-5 sm:flex-row sm:justify-end">
            <Button variant="secondary" size="lg" icon={<RotateCcw className="size-4" aria-hidden />} onClick={resetForm}>
              Reset
            </Button>
            <Button
              size="lg"
              icon={<Ticket className="size-4" aria-hidden />}
              loading={mutation.isPending}
              onClick={submit}
              disabled={!!created}
            >
              Create token
            </Button>
          </div>
        </Card>

        <div ref={resultRef} className="flex scroll-mt-20 flex-col gap-4 lg:sticky lg:top-6 lg:self-start">
          {created ? (
            <CreatedToken
              entry={created}
              onPrint={() => printTicket(created.token.id)}
              onNew={resetForm}
              onRegister={() => navigate(`/app/registration/new-patient?fromToken=${created.token.id}`)}
              onQueue={() => navigate("/app/reception/queue")}
            />
          ) : (
            <Card className="p-5">
              <p className="text-[12px] font-medium uppercase tracking-wide text-text-secondary">Ticket preview</p>
              <div className="mt-3 flex flex-col items-center gap-2 rounded-xl border border-dashed border-border-strong bg-surface-sunken px-4 py-6 text-center">
                {/* The letter is known from the choices; the number only once the token exists. */}
                <p className="flex items-center gap-1.5 font-mono text-[44px] font-bold leading-none" aria-label="Ticket number not given yet">
                  <span className={previewLetter ? "text-text-primary" : "text-text-secondary/40"}>{previewLetter ?? "?"}</span>
                  {[0, 1, 2].map((slot) => (
                    <span key={slot} className="h-9 w-6 rounded-md border-2 border-dashed border-border-strong" aria-hidden />
                  ))}
                </p>
                {kind === "EMERGENCY" && (
                  <span className="rounded-full bg-danger-500 px-2.5 py-0.5 text-[11px] font-semibold uppercase tracking-wide text-white">
                    Emergency
                  </span>
                )}
                {kind === "PHARMACY" && (
                  <span className="rounded-full bg-brand-600 px-2.5 py-0.5 text-[11px] font-semibold uppercase tracking-wide text-white">
                    Pharmacy
                  </span>
                )}
                <p className="text-[14px] font-medium text-text-primary">{previewName}</p>
                <p className="text-[12.5px] text-text-secondary">
                  {kind === "PHARMACY" && registered === "yes" ? "Pharmacy queue" : stream ? streams.label(stream) : "Choose a stream"}
                </p>
                {registered === "no" && (
                  <p className="mt-1 rounded-lg bg-warning-50 px-3 py-1.5 text-[12px] font-medium text-warning-600">
                    {kind === "PHARMACY" ? "Not registered — registers first, then pharmacy" : "Not registered — queues to register first"}
                  </p>
                )}
              </div>
              <p className="mt-3 text-[12px] leading-snug text-text-secondary">
                The number is given when the token is created. Each stream numbers its own tickets for the day.
              </p>
            </Card>
          )}

          {recent.length > 0 && (
            <Card className="p-0">
              <p className="border-b border-border-subtle px-5 py-3 text-[12px] font-medium uppercase tracking-wide text-text-secondary">
                Issued at this desk
              </p>
              <ul className="divide-y divide-border-subtle">
                {recent.map((entry) => (
                  <li key={entry.token.id} className="flex items-center justify-between gap-3 px-5 py-2.5">
                    <span className="flex min-w-0 items-center gap-3">
                      <span className="font-mono text-[15px] font-semibold text-text-primary">{entry.token.tokenCode}</span>
                      <span className="truncate text-[13px] text-text-secondary">{entry.patientName}</span>
                    </span>
                    <button
                      type="button"
                      onClick={() => printTicket(entry.token.id)}
                      className="rounded-md p-1.5 text-text-secondary hover:bg-surface-sunken hover:text-text-primary"
                      aria-label={`Reprint ${entry.token.tokenCode}`}
                      title="Reprint"
                    >
                      <Printer className="size-4" aria-hidden />
                    </button>
                  </li>
                ))}
              </ul>
            </Card>
          )}
        </div>
      </div>
    </div>
  );
}

function CreatedToken({
  entry,
  onPrint,
  onNew,
  onRegister,
  onQueue,
}: {
  entry: QueueEntry;
  onPrint: () => void;
  onNew: () => void;
  onRegister: () => void;
  onQueue: () => void;
}) {
  const sms = smsOutcome(entry);
  const streams = useServiceStreams();
  const walkIn = entry.token.awaitingRegistration;
  const where = entry.token.tokenType === "PHARMACY" ? "the pharmacy queue" : `the ${streams.label(entry.token.serviceStream)} queue`;
  return (
    <motion.div initial={{ opacity: 0, scale: 0.97 }} animate={{ opacity: 1, scale: 1 }} transition={{ duration: 0.2 }}>
      <Card className="overflow-hidden p-0">
        <div className="flex flex-col items-center gap-2 bg-brand-500 px-5 py-6 text-center text-white">
          <CheckCircle2 className="size-6" aria-hidden />
          <p className="text-[12.5px] font-medium uppercase tracking-wide opacity-90">Token created</p>
          <p className="font-mono text-[56px] font-bold leading-none tabular-nums">{entry.token.tokenCode}</p>
          {entry.token.priority === "EMERGENCY" && (
            <span className="rounded-full bg-white px-2.5 py-0.5 text-[11px] font-bold uppercase tracking-wide text-critical-600">
              Emergency
            </span>
          )}
          <p className="text-[14px] font-medium">{entry.patientName}</p>
        </div>
        <div className="flex flex-col gap-3 p-5">
          {walkIn ? (
            <p className="flex items-start gap-2 rounded-lg bg-warning-50 px-3 py-2 text-[13px] text-warning-600">
              <UserRoundPlus className="mt-0.5 size-4 shrink-0" aria-hidden />
              {entry.intake?.toPharmacy
                ? "Waiting to register. Once registered they move to the pharmacy queue with a new P ticket."
                : `Waiting to register. Once registered they keep this ticket and join ${where}.`}
            </p>
          ) : (
            <p className="text-[13px] text-text-secondary">
              Now waiting in {where}
              {entry.patientMpi ? ` · ${entry.patientMpi}` : ""}.
            </p>
          )}
          {sms && (
            <p
              className={clsx(
                "flex items-start gap-2 rounded-lg px-3 py-2 text-[12.5px]",
                sms.tone === "ok" && "bg-brand-500/10 text-text-accent",
                sms.tone === "warn" && "bg-surface-sunken text-text-secondary",
                sms.tone === "error" && "bg-critical-50 text-critical-600",
              )}
            >
              {sms.tone === "error" ? (
                <X className="mt-0.5 size-3.5 shrink-0" aria-hidden />
              ) : (
                <MessageSquareText className="mt-0.5 size-3.5 shrink-0" aria-hidden />
              )}
              {sms.text}
            </p>
          )}
          <Button size="lg" className="w-full" icon={<Printer className="size-4" aria-hidden />} onClick={onPrint}>
            Print ticket
          </Button>
          {walkIn && (
            <Button
              variant="secondary"
              size="lg"
              className="w-full"
              icon={<UserRoundPlus className="size-4" aria-hidden />}
              onClick={onRegister}
            >
              Register now
            </Button>
          )}
          <div className="flex gap-2">
            <Button variant="secondary" size="md" className="flex-1" onClick={onNew}>
              New token
            </Button>
            <Button variant="secondary" size="md" className="flex-1" onClick={onQueue}>
              View queue <ArrowRight className="size-4" aria-hidden />
            </Button>
          </div>
        </div>
      </Card>
    </motion.div>
  );
}
