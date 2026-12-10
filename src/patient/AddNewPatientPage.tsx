import { useEffect, useMemo, useState } from "react";
import { Link, useLocation, useNavigate, useSearchParams } from "react-router-dom";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import clsx from "clsx";
import {
  Building2,
  CheckCircle2,
  ChevronDown,
  FolderPlus,
  Loader2,
  Search,
  Ticket,
  TicketPlus,
  UserRoundPlus,
  X,
} from "lucide-react";
import { completeTokenRegistration, listQueue, type QueueEntry } from "@/shared/api/queue";
import { defaultFacilityId, getFacilities } from "@/shared/api/facilities";
import {
  joinClinic,
  lookupPatients,
  type LookupBy,
  type PatientClinic,
  type RegistrationSearchHit,
} from "@/shared/api/patientRegistration";
import { ApiError } from "@/shared/api/client";
import { Card } from "@/shared/components/Card";
import { Button } from "@/shared/components/Button";
import { ChoiceChips } from "@/shared/components/ChoiceChips";
import { PageHeader } from "@/shared/components/PageHeader";
import { useServiceStreams } from "@/shared/lib/useServiceStreams";
import { identityDocument } from "@/shared/lib/patientIdentity";
import { TokenLinkStatus } from "@/reception/WalkInTokenBanner";
import { RegisterPatientScreen } from "./RegisterPatientScreen";
import { RegistrationChecklist } from "./RegistrationChecklist";
import type { RegisterPatientValues } from "./validation";

// Patient Registration -> Add New Patient, the way the City of Tshwane
// registers patients. Optionally pick the walk-in's token, then answer "Is the
// patient from another clinic?":
//   Yes: find their record by SA ID, MPI, file or passport number and add them
//        to this clinic (same record and MPI), then complete what's missing.
//   No:  register them as a new patient.

const dateFormat = new Intl.DateTimeFormat("en-ZA", { day: "numeric", month: "short", year: "numeric" });
const formatDate = (iso: string) => dateFormat.format(new Date(`${iso}T00:00:00`));
const timeFormat = new Intl.DateTimeFormat("en-ZA", { hour: "2-digit", minute: "2-digit" });

function localDate(): string {
  const now = new Date();
  return new Date(now.getTime() - now.getTimezoneOffset() * 60_000).toISOString().slice(0, 10);
}

function ageFrom(iso: string): number {
  const born = new Date(`${iso}T00:00:00`);
  const now = new Date();
  let age = now.getFullYear() - born.getFullYear();
  if (now.getMonth() < born.getMonth() || (now.getMonth() === born.getMonth() && now.getDate() < born.getDate())) age--;
  return age;
}

type Origin = "" | "OTHER_CLINIC" | "NEW";
const ORIGIN_OPTIONS: Array<{ value: "YES" | "NO"; label: string }> = [
  { value: "YES", label: "Yes" },
  { value: "NO", label: "No" },
];

const LOOKUP_OPTIONS: Array<{ value: LookupBy; label: string; placeholder: string }> = [
  { value: "ID_NUMBER", label: "SA ID number", placeholder: "13 digits, e.g. 9005155001084" },
  { value: "MPI_NUMBER", label: "MPI number", placeholder: "e.g. DC-0000043" },
  { value: "FILE_NUMBER", label: "File number", placeholder: "The number on their clinic file" },
  { value: "PASSPORT_NUMBER", label: "Passport / permit", placeholder: "Passport or asylum / refugee permit number" },
];

// A lookup that found nobody: what it already tells the new-patient form.
function prefillFrom(by: LookupBy, value: string): Partial<RegisterPatientValues> {
  const v = value.trim();
  if (by === "ID_NUMBER") return { nationality: "SOUTH_AFRICAN", idNumber: v };
  if (by === "PASSPORT_NUMBER") return { nationality: "NON_SOUTH_AFRICAN", passportNumber: v.toUpperCase() };
  if (by === "FILE_NUMBER") return { fileNumber: v.toUpperCase() };
  return {};
}

export function AddNewPatientPage() {
  const location = useLocation();
  const [searchParams, setSearchParams] = useSearchParams();
  const fromToken = searchParams.get("fromToken");
  const resend = (location.state as { resend?: unknown } | null)?.resend;

  const facilitiesQuery = useQuery({ queryKey: ["facilities"], queryFn: getFacilities });
  const clinics = useMemo(
    () => (facilitiesQuery.data ?? []).filter((facility) => facility.type === "CLINIC" || facility.type === "HOSPITAL"),
    [facilitiesQuery.data],
  );
  const [facilityId, setFacilityId] = useState("");
  useEffect(() => {
    const preferred = defaultFacilityId(clinics);
    if (!facilityId && preferred) setFacilityId(preferred);
  }, [facilityId, clinics]);
  const facility = clinics.find((c) => c.id === facilityId);

  // "Is the patient from another clinic?" (kept in the address, so a refresh keeps the step).
  const origin: Origin = resend
    ? "NEW"
    : searchParams.get("from") === "other"
      ? "OTHER_CLINIC"
      : searchParams.get("from") === "new"
        ? "NEW"
        : "";
  const [prefill, setPrefill] = useState<Partial<RegisterPatientValues>>({});
  const [lookupStart, setLookupStart] = useState<{ by: LookupBy; value: string } | null>(null);
  const [registrationFormKey, setRegistrationFormKey] = useState(0);
  // Both read the address as it is now (not as of the last render), so picking a
  // token and answering the question in quick succession keeps both.
  function chooseOrigin(next: Origin) {
    const params = new URLSearchParams(window.location.search);
    if (next === "OTHER_CLINIC") params.set("from", "other");
    else if (next === "NEW") params.set("from", "new");
    else params.delete("from");
    setSearchParams(params, { replace: true });
  }

  // Today's walk-in tokens at this clinic still waiting to register.
  const waitingQuery = useQuery({
    queryKey: ["queue", facilityId, "registration-picker"],
    queryFn: () =>
      listQueue(facilityId, {
        lane: "REGISTRATION",
        statuses: ["ISSUED", "CALLED", "MISSED"],
        date: localDate(),
        page: 0,
        pageSize: 100,
      }),
    enabled: !!facilityId,
    refetchInterval: 15000,
  });
  const waiting = waitingQuery.data?.items ?? [];
  const selectedToken = waiting.find((entry) => entry.token.id === fromToken) ?? null;

  function chooseToken(entry: QueueEntry | null) {
    const next = new URLSearchParams(window.location.search);
    if (entry) next.set("fromToken", entry.token.id);
    else next.delete("fromToken");
    setSearchParams(next, { replace: true });
  }

  function startNextRegistration() {
    setPrefill({});
    setLookupStart(null);
    const next = new URLSearchParams(window.location.search);
    next.set("from", "new");
    next.delete("fromToken");
    setSearchParams(next, { replace: true });
    setRegistrationFormKey((key) => key + 1);
  }

  return (
    <div className="mx-auto flex w-full max-w-3xl flex-col gap-5">
      <PageHeader
        title="Add new patient"
        description="Register a new patient, or add one from another clinic to this one: one record and MPI number per person."
        action={
          clinics.length > 1 ? (
            <div className="relative">
              <select
                value={facilityId}
                onChange={(e) => setFacilityId(e.target.value)}
                aria-label="Clinic"
                className="h-11 appearance-none rounded-lg border border-border-strong bg-surface-raised pl-3.5 pr-10 text-[14px] text-text-primary outline-none focus:border-brand-400 focus:ring-2 focus:ring-brand-100"
              >
                {clinics.map((c) => (
                  <option key={c.id} value={c.id}>
                    {c.name}
                  </option>
                ))}
              </select>
              <ChevronDown
                className="pointer-events-none absolute inset-y-0 right-3 my-auto size-4 text-text-secondary"
                aria-hidden
              />
            </div>
          ) : undefined
        }
      />

      <TokenPicker
        waiting={waiting}
        loading={waitingQuery.isLoading}
        selected={selectedToken}
        selectedId={fromToken}
        onChoose={chooseToken}
      />

      {!resend && (
        <Card className="p-5">
          <h2 className="text-[15px] font-semibold text-text-primary">1. Is the patient from another clinic?</h2>
          <p className="mb-3 mt-0.5 text-[13px] text-text-secondary">
            Already registered at another clinic? Find their record and add them here, so they keep one record, one MPI
            number and their history.
          </p>
          <ChoiceChips
            label="Is the patient from another clinic?"
            hideLabel
            options={ORIGIN_OPTIONS}
            value={origin === "OTHER_CLINIC" ? "YES" : origin === "NEW" ? "NO" : ""}
            onChange={(answer) => {
              setLookupStart(null);
              chooseOrigin(answer === "YES" ? "OTHER_CLINIC" : "NEW");
            }}
          />
        </Card>
      )}

      {origin === "OTHER_CLINIC" && facilityId && (
        <FromAnotherClinic
          key={`${facilityId}-${fromToken ?? ""}-${lookupStart?.value ?? ""}`}
          facilityId={facilityId}
          facilityName={facility?.name ?? "this clinic"}
          walkIn={selectedToken}
          start={lookupStart}
          onRegisterNew={(by, value) => {
            setPrefill(prefillFrom(by, value));
            chooseOrigin("NEW");
          }}
        />
      )}

      {origin === "NEW" && (
        <RegisterPatientScreen
          key={`${fromToken ?? "no-token"}-${registrationFormKey}`}
          facilityId={facilityId || undefined}
          facilityName={facility?.name}
          prefill={prefill}
          onBackToSearch={resend ? undefined : () => chooseOrigin("")}
          onBackToRegistration={startNextRegistration}
          onUseExisting={(by, value) => {
            setLookupStart({ by, value });
            chooseOrigin("OTHER_CLINIC");
          }}
        />
      )}
    </div>
  );
}

// Optional: the walk-in's token from the reception desk. Picking one fills in
// what they gave at the desk and, once registered, keeps their place in the queue.
function TokenPicker({
  waiting,
  loading,
  selected,
  selectedId,
  onChoose,
}: {
  waiting: QueueEntry[];
  loading: boolean;
  selected: QueueEntry | null;
  selectedId: string | null;
  onChoose: (entry: QueueEntry | null) => void;
}) {
  const [open, setOpen] = useState(false);
  const [filter, setFilter] = useState("");
  const streams = useServiceStreams();
  const needle = filter.trim().toLowerCase();
  const shown = waiting.filter(
    (entry) =>
      !needle ||
      entry.token.tokenCode.toLowerCase().includes(needle) ||
      entry.patientName.toLowerCase().includes(needle) ||
      (entry.intake?.idNumber ?? "").includes(needle),
  );
  return (
    <Card className="p-4">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex items-center gap-2.5">
          <span className="flex size-9 items-center justify-center rounded-lg bg-brand-500/10 text-text-accent">
            <Ticket className="size-4" aria-hidden />
          </span>
          <div>
            <p className="text-[13.5px] font-semibold text-text-primary">Walk-in token (optional)</p>
            <p className="text-[12.5px] text-text-secondary">
              {selected
                ? `${selected.token.tokenCode} · ${selected.patientName}`
                : selectedId
                  ? "Token from the queue"
                  : loading
                    ? "Loading today's tokens…"
                    : `${waiting.length} waiting to register at this clinic today`}
            </p>
          </div>
        </div>
        <div className="flex items-center gap-2">
          {selectedId && (
            <Button variant="secondary" size="md" icon={<X className="size-4" aria-hidden />} onClick={() => onChoose(null)}>
              No token
            </Button>
          )}
          <Button
            variant="secondary"
            size="md"
            aria-expanded={open}
            onClick={() => setOpen((value) => !value)}
            disabled={waiting.length === 0}
          >
            {selectedId ? "Change token" : "Choose token"}
            <ChevronDown className={clsx("size-4 transition-transform", open && "rotate-180")} aria-hidden />
          </Button>
        </div>
      </div>
      {open && (
        <div className="mt-3 flex flex-col gap-2 border-t border-border-subtle pt-3">
          <div className="relative">
            <Search className="pointer-events-none absolute inset-y-0 left-3 my-auto size-4 text-text-secondary" aria-hidden />
            <input
              value={filter}
              onChange={(e) => setFilter(e.target.value)}
              placeholder="Find a token by code (A004), name or ID number"
              aria-label="Find a token"
              autoFocus
              className="h-10 w-full rounded-lg border border-border-strong bg-surface-raised pl-10 pr-3 text-[14px] text-text-primary outline-none focus:border-brand-400 focus:ring-2 focus:ring-brand-100"
            />
          </div>
          {shown.length === 0 ? (
            <p className="px-1 py-2 text-[13px] text-text-secondary">No waiting token matches.</p>
          ) : (
            <ul className="max-h-72 divide-y divide-border-subtle overflow-y-auto rounded-lg border border-border-subtle">
              {shown.map((entry) => (
                <li key={entry.token.id}>
                  <button
                    type="button"
                    onClick={() => {
                      onChoose(entry);
                      setOpen(false);
                      setFilter("");
                    }}
                    className={clsx(
                      "flex w-full items-center justify-between gap-3 px-3.5 py-2.5 text-left hover:bg-surface-sunken",
                      entry.token.id === selectedId && "bg-brand-500/10",
                    )}
                  >
                    <span className="flex min-w-0 items-center gap-3">
                      <span className="font-mono text-[15px] font-semibold text-text-primary">{entry.token.tokenCode}</span>
                      <span className="min-w-0">
                        <span className="block truncate text-[13.5px] font-medium text-text-primary">{entry.patientName}</span>
                        <span className="block text-[12px] text-text-secondary">
                          {entry.intake?.idNumber ? `ID ${entry.intake.idNumber} · ` : ""}
                          {entry.intake?.toPharmacy ? "Collecting medicine" : streams.label(entry.token.serviceStream)}
                        </span>
                      </span>
                    </span>
                    <span className="shrink-0 text-[12px] text-text-secondary">
                      {timeFormat.format(new Date(entry.token.issuedAt))}
                    </span>
                  </button>
                </li>
              ))}
            </ul>
          )}
        </div>
      )}
    </Card>
  );
}

// "Yes, from another clinic": find their record by one exact number, then add
// them to this clinic.
function FromAnotherClinic({
  facilityId,
  facilityName,
  walkIn,
  start,
  onRegisterNew,
}: {
  facilityId: string;
  facilityName: string;
  walkIn: QueueEntry | null;
  start: { by: LookupBy; value: string } | null;
  onRegisterNew: (by: LookupBy, value: string) => void;
}) {
  // A walk-in who gave an SA ID number at the desk is looked up by it straight away.
  const initial = start ?? (walkIn?.intake?.idNumber ? { by: "ID_NUMBER" as const, value: walkIn.intake.idNumber } : null);
  const [by, setBy] = useState<LookupBy>(initial?.by ?? "ID_NUMBER");
  const [input, setInput] = useState(initial?.value ?? "");
  const [submitted, setSubmitted] = useState<{ by: LookupBy; value: string } | null>(initial);
  const option = LOOKUP_OPTIONS.find((o) => o.value === by) ?? LOOKUP_OPTIONS[0];
  const lookup = useQuery({
    queryKey: ["patient-lookup", submitted?.by, submitted?.value],
    queryFn: () => lookupPatients((submitted as { by: LookupBy }).by, (submitted as { value: string }).value),
    enabled: !!submitted,
  });
  const hits = lookup.data ?? [];
  const submittedLabel = LOOKUP_OPTIONS.find((o) => o.value === submitted?.by)?.label ?? "";

  return (
    <Card className="p-5">
      <h2 className="text-[15px] font-semibold text-text-primary">2. Find their record</h2>
      <p className="mb-3 mt-0.5 text-[13px] text-text-secondary">Search every clinic with one of their numbers.</p>
      <ChoiceChips
        label="Search by"
        size="sm"
        options={LOOKUP_OPTIONS}
        value={by}
        onChange={(next) => {
          setBy(next);
          setInput("");
          setSubmitted(null);
        }}
      />
      <form
        className="mt-3 flex gap-2"
        onSubmit={(e) => {
          e.preventDefault();
          if (input.trim()) setSubmitted({ by, value: input.trim() });
        }}
      >
        <div className="relative flex-1">
          <Search className="pointer-events-none absolute inset-y-0 left-3 my-auto size-4 text-text-secondary" aria-hidden />
          <input
            value={input}
            onChange={(e) => setInput(e.target.value)}
            placeholder={option.placeholder}
            aria-label={option.label}
            autoFocus
            className="h-11 w-full rounded-lg border border-border-strong bg-surface-raised pl-10 pr-3 text-[15px] text-text-primary outline-none focus:border-brand-400 focus:ring-2 focus:ring-brand-100"
          />
        </div>
        <Button type="submit" size="md" icon={<Search className="size-4" aria-hidden />} disabled={!input.trim()}>
          Find
        </Button>
      </form>

      {lookup.isLoading && (
        <p className="mt-4 flex items-center gap-2 text-[13px] text-text-secondary">
          <Loader2 className="size-4 animate-spin" aria-hidden /> Searching every clinic…
        </p>
      )}
      {lookup.isError && (
        <p className="mt-4 text-[13px] text-critical-600">
          {lookup.error instanceof ApiError ? lookup.error.message : "Couldn't search. Try again."}
        </p>
      )}
      {submitted && !lookup.isLoading && !lookup.isError && hits.length === 0 && (
        <div className="mt-4 flex flex-wrap items-center justify-between gap-3 rounded-lg bg-surface-sunken px-3.5 py-3">
          <p className="text-[13.5px] text-text-primary">
            No patient has {submittedLabel.toLowerCase()} “{submitted.value}”. Check the number or try another one.
          </p>
          <Button
            variant="secondary"
            size="md"
            icon={<UserRoundPlus className="size-4" aria-hidden />}
            onClick={() => onRegisterNew(submitted.by, submitted.value)}
          >
            Register as a new patient
          </Button>
        </div>
      )}
      {/* Kept on screen while a refresh runs, so an "added" panel isn't lost. */}
      {hits.length > 0 && (
        <ul className="mt-4 flex flex-col gap-3">
          {hits.map((hit) => (
            <FoundPatient key={hit.patient.id} hit={hit} facilityId={facilityId} facilityName={facilityName} walkIn={walkIn} />
          ))}
        </ul>
      )}
    </Card>
  );
}

// One patient the lookup found: who they are, the clinics they attend, and
// "Add to this clinic" (or, if they already attend it, what's next).
function FoundPatient({
  hit,
  facilityId,
  facilityName,
  walkIn,
}: {
  hit: RegistrationSearchHit;
  facilityId: string;
  facilityName: string;
  walkIn: QueueEntry | null;
}) {
  const queryClient = useQueryClient();
  const navigate = useNavigate();
  const p = hit.patient;
  const here = hit.clinics.find((c) => c.facilityId === facilityId) ?? null;
  const [fileNumber, setFileNumber] = useState("");
  const [joined, setJoined] = useState<PatientClinic | null>(null);
  const linkToken = useMutation({
    mutationFn: (patientId: string) => completeTokenRegistration((walkIn as QueueEntry).token.id, patientId),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ["queue"] }),
  });
  const join = useMutation({
    mutationFn: () => joinClinic(p.id, facilityId, fileNumber),
    onSuccess: (clinic) => {
      setJoined(clinic);
      queryClient.invalidateQueries({ queryKey: ["patients", p.id] });
      queryClient.invalidateQueries({ queryKey: ["patient-lookup"] });
      if (walkIn?.token.awaitingRegistration) linkToken.mutate(p.id);
    },
  });

  return (
    <li className="overflow-hidden rounded-xl border border-border-subtle">
      <div className="flex flex-wrap items-start gap-3 px-4 py-3.5">
        <span className="flex size-10 shrink-0 items-center justify-center rounded-full bg-brand-500/10 text-[13px] font-semibold text-text-accent">
          {(p.firstName[0] ?? "") + (p.lastName[0] ?? "")}
        </span>
        <div className="min-w-0 flex-1">
          <p className="text-[15px] font-semibold text-text-primary">
            {p.firstName} {p.lastName}
            {p.archived && <span className="ml-2 text-[12px] font-medium text-text-secondary">(archived)</span>}
          </p>
          <p className="text-[12.5px] text-text-secondary">
            <span className="font-mono">{p.mpiNumber}</span> · {identityDocument(p)} · Born {formatDate(p.dateOfBirth)} (
            {ageFrom(p.dateOfBirth)}) · {p.gender === "MALE" ? "Male" : p.gender === "FEMALE" ? "Female" : "Other"}
          </p>
          <div className="mt-2 flex flex-wrap gap-1.5">
            {hit.clinics.length === 0 ? (
              <span className="text-[12px] text-text-secondary">Not linked to a clinic yet</span>
            ) : (
              hit.clinics.map((c) => (
                <span
                  key={c.id}
                  className={clsx(
                    "inline-flex items-center gap-1 rounded-full px-2.5 py-0.5 text-[12px]",
                    c.facilityId === facilityId ? "bg-brand-500/10 text-text-accent" : "bg-surface-sunken text-text-secondary",
                  )}
                >
                  <Building2 className="size-3" aria-hidden />
                  {c.facilityName}
                  {c.howJoined === "REGISTERED_HERE" && " · registered"}
                  {c.fileNumber && <span className="font-mono"> · File {c.fileNumber}</span>}
                </span>
              ))
            )}
          </div>
        </div>
      </div>

      <div className="border-t border-border-subtle bg-surface-sunken/40 px-4 py-3.5">
        {joined ? (
          <JoinedPanel
            hit={hit}
            clinic={joined}
            facilityId={facilityId}
            facilityName={facilityName}
            walkIn={walkIn}
            linkToken={linkToken}
          />
        ) : p.archived ? (
          <div className="flex flex-wrap items-center justify-between gap-3">
            <p className="text-[13px] text-text-secondary">This record is archived, so it can't be added to a clinic.</p>
            <Link to={`/app/patients/${p.id}`} className="text-[13px] font-medium text-text-accent hover:underline">
              Open record
            </Link>
          </div>
        ) : here ? (
          <div className="flex flex-wrap items-center justify-between gap-3">
            <p className="flex items-center gap-2 text-[13.5px] text-text-primary">
              <CheckCircle2 className="size-4 text-success-500" aria-hidden />
              Already a patient at {facilityName}
              {here.fileNumber ? ` (file ${here.fileNumber})` : ""}.
            </p>
            <div className="flex flex-wrap gap-2">
              <Button
                variant="secondary"
                size="md"
                onClick={() => navigate(`/app/patients/${p.id}?complete=1&clinic=${facilityId}`)}
              >
                Open record
              </Button>
              {walkIn?.token.awaitingRegistration ? (
                <Button
                  size="md"
                  icon={<Ticket className="size-4" aria-hidden />}
                  loading={linkToken.isPending}
                  disabled={linkToken.isSuccess}
                  onClick={() => linkToken.mutate(p.id)}
                >
                  {linkToken.isSuccess ? `Token ${walkIn.token.tokenCode} linked` : `Give them token ${walkIn.token.tokenCode}`}
                </Button>
              ) : (
                <Button
                  size="md"
                  icon={<TicketPlus className="size-4" aria-hidden />}
                  onClick={() => navigate(`/app/reception/manual-token?patientId=${p.id}`)}
                >
                  Issue token
                </Button>
              )}
            </div>
            {linkToken.isError && (
              <p className="w-full text-[13px] text-critical-600">
                {linkToken.error instanceof ApiError ? linkToken.error.message : "Couldn't link the token."}
              </p>
            )}
          </div>
        ) : (
          <form
            className="flex flex-wrap items-end gap-3"
            onSubmit={(e) => {
              e.preventDefault();
              join.mutate();
            }}
          >
            <label className="flex min-w-[220px] flex-1 flex-col gap-1.5">
              <span className="text-[13px] font-medium text-text-primary">
                File number at {facilityName} <span className="font-normal text-text-secondary">(optional)</span>
              </span>
              <span className="relative">
                <FolderPlus className="pointer-events-none absolute inset-y-0 left-3 my-auto size-4 text-text-secondary" aria-hidden />
                <input
                  value={fileNumber}
                  onChange={(e) => setFileNumber(e.target.value)}
                  placeholder="If the clinic opens a paper file"
                  className="h-11 w-full rounded-lg border border-border-strong bg-surface-raised pl-10 pr-3 text-[14px] text-text-primary outline-none focus:border-brand-400 focus:ring-2 focus:ring-brand-100"
                />
              </span>
            </label>
            <Button type="submit" size="md" loading={join.isPending} icon={<Building2 className="size-4" aria-hidden />}>
              Add to {facilityName}
            </Button>
            {join.isError && (
              <p className="w-full text-[13px] text-critical-600">
                {join.error instanceof ApiError ? join.error.message : "Couldn't add them. Try again."}
              </p>
            )}
          </form>
        )}
      </div>
    </li>
  );
}

// Added: what happened, the walk-in's token, and what their registration is
// still missing (fingerprints, photo, address, citizenship, next of kin).
function JoinedPanel({
  hit,
  clinic,
  facilityId,
  facilityName,
  walkIn,
  linkToken,
}: {
  hit: RegistrationSearchHit;
  clinic: PatientClinic;
  facilityId: string;
  facilityName: string;
  walkIn: QueueEntry | null;
  linkToken: Parameters<typeof TokenLinkStatus>[0]["mutation"];
}) {
  const navigate = useNavigate();
  const p = hit.patient;
  return (
    <div className="flex flex-col gap-4">
      <div className="flex items-start gap-2.5">
        <CheckCircle2 className="mt-0.5 size-5 shrink-0 text-success-500" aria-hidden />
        <div>
          <p className="text-[14px] font-semibold text-text-primary">
            {p.firstName} {p.lastName} is now a patient at {facilityName}
          </p>
          <p className="text-[12.5px] text-text-secondary">
            Same record and MPI number ({p.mpiNumber}): their history from other clinics stays with them.
            {clinic.fileNumber ? ` File number here: ${clinic.fileNumber}.` : ""}
          </p>
        </div>
      </div>
      {walkIn?.token.awaitingRegistration && (
        <TokenLinkStatus tokenCode={walkIn.token.tokenCode} mutation={linkToken} onRetry={() => linkToken.mutate(p.id)} />
      )}
      <div>
        <p className="mb-2 text-[13.5px] font-semibold text-text-primary">Complete their registration</p>
        <RegistrationChecklist patientId={p.id} citizenship={p.citizenshipStatus} facilityId={facilityId} />
      </div>
      <div className="flex flex-wrap gap-2">
        <Button size="md" onClick={() => navigate(`/app/patients/${p.id}?complete=1&clinic=${facilityId}`)}>
          Open their record
        </Button>
        {!walkIn?.token.awaitingRegistration && (
          <Button
            variant="secondary"
            size="md"
            icon={<TicketPlus className="size-4" aria-hidden />}
            onClick={() => navigate(`/app/reception/manual-token?patientId=${p.id}`)}
          >
            Issue token
          </Button>
        )}
      </div>
    </div>
  );
}
