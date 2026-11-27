import { useEffect, useMemo, useRef, useState, type ReactNode } from "react";
import { Link, useSearchParams } from "react-router-dom";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import clsx from "clsx";
import {
  AlertTriangle,
  CalendarClock,
  CheckCircle2,
  ChevronDown,
  ClipboardCheck,
  HeartPulse,
  History,
  IdCard,
  ListOrdered,
  Loader2,
  Pencil,
  Printer,
  Search,
  Stethoscope,
  Ticket,
  UserRound,
  UserRoundPlus,
  Users,
  X,
} from "lucide-react";
import { useAuth } from "@/auth/AuthContext";
import { consultationRoomsKey, listConsultationRooms } from "@/shared/api/consultationRooms";
import { defaultFacilityId, getFacilities } from "@/shared/api/facilities";
import {
  getPatient,
  listPatients,
  searchPatients,
  type Patient,
} from "@/shared/api/patients";
import { listQueue, type QueueEntry } from "@/shared/api/queue";
import { PatientPhoto } from "@/patient/PatientPhoto";
import { VisitSmsNotice } from "./VisitSmsNotice";
import { addVisit, getNewVisitContext, type AddedVisit, type FirstStop, type ReferralSource, type VisitType } from "@/shared/api/visits";
import { ApiError } from "@/shared/api/client";
import { Button } from "@/shared/components/Button";
import { Card } from "@/shared/components/Card";
import { ChoiceChips } from "@/shared/components/ChoiceChips";
import { PageHeader } from "@/shared/components/PageHeader";
import { Select } from "@/shared/components/Select";
import { identityDocument } from "@/shared/lib/patientIdentity";
import { GENDER_OPTIONS, TITLE_OPTIONS, optionLabel } from "@/shared/lib/patientOptions";
import { printQueueTicket } from "@/shared/lib/printTicket";
import { useServiceStreams } from "@/shared/lib/useServiceStreams";
import {
  FIRST_STOP_OPTIONS,
  PATIENT_CATEGORY_LABEL,
  REFERRAL_SOURCE_OPTIONS,
  VISIT_TYPE_LABEL,
  VISIT_TYPE_OPTIONS,
} from "@/shared/lib/visitOptions";
import { fullAddress, usePatientProfile } from "./patientProfileView";

// Patient Registration -> Add New Visit, the way the City of Tshwane records a
// visit. A patient can visit as often as they need; every visit gets its own
// visit number (VST261117-03). Reception:
//   - picks the walk-in ticket the patient is holding, if any (top of the page);
//   - searches for the patient and selects them;
//   - confirms their details with them and allocates the stream;
//   - saves. The visit goes on the ticket the patient already holds (a walk-in
//     ticket, or an unfinished ticket from the manual token desk), or a new ticket
//     is issued when no ticket is found.

const dateFormat = new Intl.DateTimeFormat("en-ZA", { day: "numeric", month: "short", year: "numeric" });
const dateTimeFormat = new Intl.DateTimeFormat("en-ZA", { dateStyle: "medium", timeStyle: "short" });
const formatDate = (iso: string) => dateFormat.format(new Date(iso.length === 10 ? `${iso}T00:00:00` : iso));

function ageFrom(iso: string): number {
  const born = new Date(`${iso}T00:00:00`);
  const now = new Date();
  let age = now.getFullYear() - born.getFullYear();
  if (now.getMonth() < born.getMonth() || (now.getMonth() === born.getMonth() && now.getDate() < born.getDate())) age--;
  return age;
}

const titleCase = (value: string) => value.charAt(0) + value.slice(1).toLowerCase();

function walkInName(entry: QueueEntry): string {
  return entry.intake?.firstName ? `${entry.intake.firstName} ${entry.intake.lastName ?? ""}`.trim() : entry.patientName;
}

export function AddNewVisitPage() {
  const [searchParams, setSearchParams] = useSearchParams();
  const patientId = searchParams.get("patient");
  const ticketId = searchParams.get("ticket");

  const facilitiesQuery = useQuery({ queryKey: ["facilities"], queryFn: getFacilities });
  const clinics = useMemo(
    () => (facilitiesQuery.data ?? []).filter((f) => f.type === "CLINIC" || f.type === "HOSPITAL"),
    [facilitiesQuery.data],
  );
  const [facilityId, setFacilityId] = useState("");
  useEffect(() => {
    const requested = searchParams.get("facility");
    const preferred = clinics.find((clinic) => clinic.id === requested)?.id ?? defaultFacilityId(clinics);
    if (!facilityId && preferred) setFacilityId(preferred);
  }, [facilityId, clinics, searchParams]);
  const facility = clinics.find((c) => c.id === facilityId);

  // All unfinished walk-in tickets, including patients who arrived before midnight.
  const walkInQuery = useQuery({
    queryKey: ["queue", facilityId, "registration-picker"],
    queryFn: () =>
      listQueue(facilityId, {
        lane: "REGISTRATION",
        statuses: ["ISSUED", "CALLED", "MISSED"],
        page: 0,
        pageSize: 100,
      }),
    enabled: !!facilityId,
    refetchInterval: 15000,
  });
  const walkIns = walkInQuery.data?.items ?? [];
  const walkIn = walkIns.find((entry) => entry.token.id === ticketId) ?? null;

  const [added, setAdded] = useState<AddedVisit | null>(null);

  // Read the address as it is now, so choosing a ticket and a patient in
  // quick succession keeps both.
  function setParam(name: string, value: string | null) {
    const next = new URLSearchParams(window.location.search);
    if (value) next.set(name, value);
    else next.delete(name);
    setSearchParams(next, { replace: true });
  }
  function startOver() {
    setSearchParams(new URLSearchParams(), { replace: true });
    setAdded(null);
  }

  return (
    <div className="mx-auto flex w-full max-w-4xl flex-col gap-5">
      <PageHeader
        title="Add new visit"
        description="Every visit gets its own visit number. Find the patient, confirm their details and choose the stream."
        action={
          clinics.length > 1 ? (
            <div className="relative">
              <select
                value={facilityId}
                onChange={(e) => {
                  setFacilityId(e.target.value);
                  startOver();
                }}
                aria-label="Clinic"
                className="h-11 appearance-none rounded-lg border border-border-strong bg-surface-raised pl-3.5 pr-10 text-[14px] text-text-primary outline-none focus:border-brand-400 focus:ring-2 focus:ring-brand-100"
              >
                {clinics.map((c) => (
                  <option key={c.id} value={c.id}>
                    {c.name}
                  </option>
                ))}
              </select>
              <ChevronDown className="pointer-events-none absolute inset-y-0 right-3 my-auto size-4 text-text-secondary" aria-hidden />
            </div>
          ) : undefined
        }
      />

      {added ? (
        <VisitAdded added={added} facilityName={facility?.name ?? "the clinic"} onAnother={startOver} />
      ) : (
        <>
          <WalkInTicketCard
            walkIns={walkIns}
            loading={walkInQuery.isLoading}
            selected={walkIn}
            onChoose={(entry) => setParam("ticket", entry?.token.id ?? null)}
          />
          {patientId && facilityId ? (
            <VisitForm
              key={`${patientId}-${facilityId}`}
              patientId={patientId}
              facilityId={facilityId}
              facilityName={facility?.name ?? "this clinic"}
              walkIn={walkIn}
              walkIns={walkIns}
              onChooseWalkIn={(entry) => setParam("ticket", entry.token.id)}
              onChangePatient={() => setParam("patient", null)}
              onAdded={setAdded}
            />
          ) : (
            <FindPatient
              key={walkIn?.token.id ?? "no-ticket"}
              initialQuery={walkIn ? walkIn.intake?.idNumber || walkInName(walkIn) : ""}
              onChoose={(patient) => setParam("patient", patient.id)}
            />
          )}
        </>
      )}
    </div>
  );
}

// ---- Walk-in ticket (top of the page) -------------------------------------------

function WalkInTicketCard({
  walkIns,
  loading,
  selected,
  onChoose,
}: {
  walkIns: QueueEntry[];
  loading: boolean;
  selected: QueueEntry | null;
  onChoose: (entry: QueueEntry | null) => void;
}) {
  const streams = useServiceStreams();
  return (
    <Card className="p-5" aria-labelledby="walk-in-ticket-heading">
      <div className="flex flex-wrap items-start gap-3">
        <span className="flex size-10 shrink-0 items-center justify-center rounded-xl bg-brand-50 text-brand-600">
          <Ticket className="size-5" aria-hidden />
        </span>
        <div className="min-w-0 flex-1">
          <h2 id="walk-in-ticket-heading" className="text-[15px] font-semibold text-text-primary">
            Walk-in ticket
          </h2>
          <p className="mt-0.5 text-[13px] text-text-secondary">
            {selected
              ? "The visit goes on this ticket, so the patient keeps their number and place in the queue (unless you choose another stream)."
              : loading
                ? "Loading waiting walk-in tickets…"
                : walkIns.length === 0
                  ? "No walk-in tickets are waiting at this clinic."
                  : `Is the patient holding a ticket from the desk? Choose it first. ${walkIns.length} waiting, including earlier days.`}
          </p>
        </div>
        {selected && (
          <Button variant="secondary" icon={<X className="size-4" aria-hidden />} onClick={() => onChoose(null)}>
            Clear
          </Button>
        )}
      </div>
      {selected ? (
        <div className="mt-4 flex flex-wrap items-center gap-3 rounded-xl border border-brand-500/40 bg-brand-500/5 px-4 py-3">
          <span className="font-mono text-[22px] font-bold text-text-primary">{selected.token.tokenCode}</span>
          <span className="min-w-0 flex-1 text-[13.5px] text-text-primary">
            <span className="font-semibold">{walkInName(selected)}</span>
            <span className="block text-[12.5px] text-text-secondary">
              {streams.label(selected.token.serviceStream)}
              {` · Issued ${dateTimeFormat.format(new Date(selected.token.issuedAt))}`}
              {selected.intake?.idNumber ? ` · ID ${selected.intake.idNumber}` : ""}
            </span>
          </span>
        </div>
      ) : (
        walkIns.length > 0 && (
          <div className="mt-4 max-w-md">
            <Select
              label="Choose the walk-in ticket"
              placeholder="Select a ticket"
              options={walkIns.map((entry) => ({
                value: entry.token.id,
                label: `${entry.token.tokenCode} · ${walkInName(entry)} · ${streams.label(entry.token.serviceStream)} · ${dateTimeFormat.format(new Date(entry.token.issuedAt))}`,
              }))}
              value=""
              onChange={(e) => onChoose(walkIns.find((entry) => entry.token.id === e.target.value) ?? null)}
            />
          </div>
        )
      )}
    </Card>
  );
}

// ---- Find the patient --------------------------------------------------------------

function useDebounced<T>(value: T, delay = 300): T {
  const [debounced, setDebounced] = useState(value);
  useEffect(() => {
    const timer = window.setTimeout(() => setDebounced(value), delay);
    return () => window.clearTimeout(timer);
  }, [value, delay]);
  return debounced;
}

// Type the MPI number (or part of it), a name, SA ID, passport, file number or
// date of birth: every patient that matches is listed to select from.
function FindPatient({ initialQuery, onChoose }: { initialQuery: string; onChoose: (patient: Patient) => void }) {
  const [query, setQuery] = useState(initialQuery);
  const q = useDebounced(query.trim());
  const enabled = q.length >= 2;
  const results = useQuery({
    queryKey: ["add-visit-search", q],
    queryFn: async () => {
      const [matches, byMpi] = await Promise.all([
        searchPatients(q),
        /\d/.test(q) ? listPatients({ page: 0, size: 10, mpiNumber: q }).then((page) => page.items) : Promise.resolve([]),
      ]);
      const seen = new Set<string>();
      return [...byMpi, ...matches].filter((p) => (seen.has(p.id) ? false : (seen.add(p.id), true)));
    },
    enabled,
  });
  const patients = results.data ?? [];

  return (
    <Card className="p-5">
      <h2 className="text-[15px] font-semibold text-text-primary">Find the patient</h2>
      <p className="mb-3 mt-0.5 text-[13px] text-text-secondary">
        Type their Master Patient Index (MPI) number, name, SA ID, passport, file number or date of birth, then select them.
      </p>
      <div className="relative">
        <Search className="pointer-events-none absolute inset-y-0 left-3 my-auto size-4 text-text-secondary" aria-hidden />
        <input
          value={query}
          onChange={(e) => setQuery(e.target.value)}
          placeholder="e.g. DC-0000231, Nomvula Dube, 8001015009087 or 01/01/1980"
          aria-label="Search for the patient"
          autoFocus
          className="h-12 w-full rounded-lg border border-border-strong bg-surface-raised pl-10 pr-10 text-[15px] text-text-primary outline-none focus:border-brand-400 focus:ring-2 focus:ring-brand-100"
        />
        {results.isFetching && (
          <Loader2 className="absolute inset-y-0 right-3 my-auto size-4 animate-spin text-text-secondary" aria-hidden />
        )}
      </div>

      {results.isError && (
        <p role="alert" className="mt-4 text-[13px] text-critical-600">
          {results.error instanceof ApiError ? results.error.message : "Couldn't search. Try again."}
        </p>
      )}
      {enabled && results.isSuccess && patients.length === 0 && (
        <div className="mt-4 flex flex-wrap items-center justify-between gap-3 rounded-lg bg-surface-sunken px-3.5 py-3">
          <p className="text-[13.5px] text-text-primary">No patient matches “{q}”. Check it, or register them first.</p>
          <Link
            to="/app/registration/new-patient"
            className="inline-flex h-11 items-center gap-2 rounded-lg border border-border-strong bg-surface-raised px-4 text-[14px] font-medium text-text-primary hover:bg-surface-sunken"
          >
            <UserRoundPlus className="size-4" aria-hidden /> Add new patient
          </Link>
        </div>
      )}
      {patients.length > 0 && (
        <>
          <p className="mb-2 mt-4 text-[12.5px] text-text-secondary" role="status">
            {patients.length === 1 ? "1 patient found" : `${patients.length} patients found`}: select the patient.
          </p>
          <ul className="flex flex-col gap-2" aria-label="Patients found">
            {patients.map((p) => (
              <li key={p.id}>
                <button
                  type="button"
                  disabled={p.archived}
                  onClick={() => onChoose(p)}
                  className="group flex w-full items-center gap-3 rounded-xl border border-border-subtle bg-surface-raised px-4 py-3 text-left transition-colors hover:border-brand-400 hover:bg-brand-50/40 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-brand-400 disabled:cursor-not-allowed disabled:opacity-60"
                >
                  <span className="flex size-10 shrink-0 items-center justify-center rounded-full bg-brand-50 text-[13px] font-semibold text-brand-700">
                    {`${p.firstName[0] ?? ""}${p.lastName[0] ?? ""}`.toUpperCase()}
                  </span>
                  <span className="min-w-0 flex-1">
                    <span className="block text-[14.5px] font-semibold text-text-primary">
                      {p.firstName} {p.lastName}
                      <span className="ml-2 font-mono text-[13px] font-medium text-text-secondary">{p.mpiNumber}</span>
                    </span>
                    <span className="block text-[12.5px] text-text-secondary">
                      {identityDocument(p)} · Born {formatDate(p.dateOfBirth)} ({ageFrom(p.dateOfBirth)}) · {titleCase(p.gender)}
                      {p.contactNumber ? ` · ${p.contactNumber}` : ""}
                      {p.archived ? " · Archived" : ""}
                    </span>
                  </span>
                  <span className="hidden shrink-0 rounded-lg bg-brand-500 px-3.5 py-2 text-[13px] font-semibold text-white group-disabled:hidden sm:inline">
                    Select
                  </span>
                </button>
              </li>
            ))}
          </ul>
        </>
      )}
    </Card>
  );
}

// ---- Confirm details, allocate the stream ----------------------------------------

function VisitForm({
  patientId,
  facilityId,
  facilityName,
  walkIn,
  walkIns,
  onChooseWalkIn,
  onChangePatient,
  onAdded,
}: {
  patientId: string;
  facilityId: string;
  facilityName: string;
  walkIn: QueueEntry | null;
  walkIns: QueueEntry[];
  onChooseWalkIn: (entry: QueueEntry) => void;
  onChangePatient: () => void;
  onAdded: (added: AddedVisit) => void;
}) {
  const queryClient = useQueryClient();
  const patientQuery = useQuery({ queryKey: ["patients", patientId], queryFn: () => getPatient(patientId) });
  const profileQuery = usePatientProfile(patientId);
  const contextQuery = useQuery({
    queryKey: ["visits", "new-visit-context", patientId, facilityId],
    queryFn: () => getNewVisitContext(patientId, facilityId),
  });
  const streams = useServiceStreams();
  const { user } = useAuth();
  const isAdmin = user?.role === "ORG_ADMIN";
  // The clinic's rooms, for a patient going straight to consultation.
  const roomsQuery = useQuery({
    queryKey: consultationRoomsKey(facilityId),
    queryFn: () => listConsultationRooms(facilityId),
  });
  const rooms = roomsQuery.data ?? [];

  const patient = patientQuery.data;
  const context = contextQuery.data;
  const profile = profileQuery.data?.profile;
  // An unfinished desk ticket, including an overnight ticket: record the visit on it.
  const deskTicket = context?.heldToday && !context.heldToday.visitRecorded ? context.heldToday : null;
  const alreadyRecorded = context?.heldToday?.visitRecorded ? context.heldToday : null;
  // The ticket the visit goes on, if any (the desk's comes first).
  const ticket = deskTicket?.token ?? walkIn?.token ?? null;

  // A walk-in ticket whose ID number is the patient's is theirs: choose it
  // (once; if reception clears it, it stays cleared).
  const matchingWalkIn = patient?.idNumber ? walkIns.find((e) => e.intake?.idNumber === patient.idNumber) ?? null : null;
  const autoChosen = useRef(false);
  useEffect(() => {
    if (autoChosen.current || !context || context.heldToday || walkIn || !matchingWalkIn) return;
    autoChosen.current = true;
    onChooseWalkIn(matchingWalkIn);
  }, [walkIn, context, matchingWalkIn, onChooseWalkIn]);

  const [stream, setStream] = useState("");
  const [subStreamId, setSubStreamId] = useState("");
  const [visitType, setVisitType] = useState<VisitType | "">("");
  const [referredBy, setReferredBy] = useState<ReferralSource | "">("");
  const [firstStop, setFirstStop] = useState<FirstStop>("VITALS");
  const [roomId, setRoomId] = useState("");
  const [showErrors, setShowErrors] = useState(false);
  const [now, setNow] = useState(() => new Date());
  useEffect(() => {
    const timer = window.setInterval(() => setNow(new Date()), 30_000);
    return () => window.clearInterval(timer);
  }, []);

  // The ticket's stream is the starting choice; reception may choose another
  // (the patient then gets a ticket in that stream). Keyed on the ticket, not
  // the object: the walk-in list refreshes every 15 s and mustn't undo a
  // change. What the walk-in told the desk suggests the visit type.
  const ticketId = ticket?.id;
  const ticketStream = ticket?.serviceStream;
  useEffect(() => {
    if (!ticketId || !ticketStream) return;
    setStream(ticketStream);
    setSubStreamId("");
  }, [ticketId, ticketStream]);
  useEffect(() => {
    const reason = !deskTicket ? walkIn?.intake?.visitReason : undefined;
    if (!reason) return;
    setVisitType(
      reason === "FOLLOW_UP"
        ? "FOLLOW_UP"
        : reason === "MEDICATION_COLLECTION"
          ? "MEDICATION_COLLECTION"
          : reason === "ROUTINE_VISIT"
            ? "ROUTINE_OUTPATIENT"
            : "NEW",
    );
  }, [walkIn, deskTicket]);

  const streamInfo = streams.get(stream);
  const subStreams = (streamInfo?.subStreams ?? []).filter((s) => s.active);
  // A walk-in who only came for medicine goes to the pharmacy whatever the
  // stream; anyone else put in another stream than their ticket's gets a new
  // ticket in that stream (the old one is cancelled).
  const toPharmacy = !deskTicket && !!walkIn?.intake?.toPharmacy;
  const newTicketFor = ticket && !toPharmacy && stream && stream !== ticket.serviceStream ? ticket : null;

  const errors = {
    stream: !stream ? "Choose the stream." : undefined,
    subStream: subStreams.length > 0 && !subStreamId ? "Choose the sub-stream." : undefined,
    visitType: !visitType ? "Choose the visit type." : undefined,
    room:
      firstStop === "CONSULTATION" && !roomId
        ? rooms.length === 0
          ? "No consultation rooms are set up: choose the vitals room."
          : "Choose the consultation room."
        : undefined,
  };
  const hasErrors = Object.values(errors).some(Boolean);

  const save = useMutation({
    mutationFn: () =>
      addVisit({
        patientId,
        facilityId,
        serviceStream: stream,
        subStreamId: subStreamId || null,
        visitType: visitType as VisitType,
        referredBy: referredBy || null,
        firstStop,
        consultationRoomId: firstStop === "CONSULTATION" ? roomId || null : null,
        walkInTokenId: deskTicket ? null : walkIn?.token.id ?? null,
      }),
    onSuccess: (result) => {
      void queryClient.invalidateQueries({ queryKey: ["queue"] });
      void queryClient.invalidateQueries({ queryKey: ["visits"] });
      void queryClient.invalidateQueries({ queryKey: ["patients", patientId] });
      onAdded(result);
    },
    onError: () => void contextQuery.refetch(),
  });

  if (patientQuery.isLoading || contextQuery.isLoading) {
    return (
      <Card className="flex items-center gap-2 p-6 text-[14px] text-text-secondary">
        <Loader2 className="size-4 animate-spin" aria-hidden /> Loading the patient…
      </Card>
    );
  }
  if (!patient || !context) {
    return (
      <Card className="space-y-3 p-6" role="alert">
        <p className="text-[14px] text-text-primary">The patient couldn't be loaded.</p>
        <Button variant="secondary" onClick={onChangePatient}>
          Find another patient
        </Button>
      </Card>
    );
  }

  const age = ageFrom(patient.dateOfBirth);
  const lastVisit = context.lastVisit;
  const blocked = patient.archived || !!alreadyRecorded;

  return (
    <>
      {/* Who, and the numbers Tshwane shows beside the MPI. */}
      <Card className="overflow-hidden">
        <div className="flex flex-wrap items-center gap-4 border-b border-border-subtle p-5">
          <PatientPhoto patientId={patientId} initials={`${patient.firstName[0] ?? ""}${patient.lastName[0] ?? ""}`} />
          <div className="min-w-0 flex-1">
            <p className="text-[12px] font-medium uppercase tracking-wide text-text-secondary">Master Patient Index</p>
            <p className="font-mono text-[18px] font-semibold text-text-primary">{patient.mpiNumber}</p>
            <p className="mt-0.5 text-[15px] font-semibold text-text-primary">
              {patient.firstName} {patient.lastName}
              <span className="ml-2 text-[13px] font-normal text-text-secondary">
                {age} years · {titleCase(patient.gender)}
              </span>
            </p>
          </div>
          <Button variant="secondary" icon={<X className="size-4" aria-hidden />} onClick={onChangePatient}>
            Change patient
          </Button>
        </div>
        <dl className="grid grid-cols-2 sm:grid-cols-4 sm:divide-x sm:divide-border-subtle">
          <Stat icon={History} label="Total visits">
            <span className="text-[20px] font-semibold">{context.totalVisits}</span>
            <span className="block text-[12px] font-normal text-text-secondary">
              {lastVisit
                ? `Last: ${formatDate(lastVisit.visitDateTime)}${lastVisit.facilityName ? `, ${lastVisit.facilityName}` : ""}`
                : "First visit"}
            </span>
          </Stat>
          <Stat icon={IdCard} label="HPRS">
            {profile?.hprsNumber ? (
              <span className="font-mono text-[15px] font-semibold">{profile.hprsNumber}</span>
            ) : (
              <span className="text-[13px] font-normal text-text-secondary">
                Not recorded ·{" "}
                <Link to={`/app/patients/${patientId}#registration-details`} className="font-medium text-brand-600 underline">
                  Add
                </Link>
              </span>
            )}
          </Stat>
          <Stat icon={Ticket} label="Token">
            {ticket ? (
              <>
                <span className="font-mono text-[18px] font-semibold">{ticket.tokenCode}</span>
                <span className="block text-[12px] font-normal text-text-secondary">
                  {deskTicket ? "Open desk ticket" : "Walk-in ticket"}
                </span>
              </>
            ) : alreadyRecorded ? (
              <span className="font-mono text-[18px] font-semibold text-critical-600">{alreadyRecorded.token.tokenCode}</span>
            ) : (
              <>
                <span className="text-[14px] font-semibold text-warning-600">Token not found</span>
                <span className="block text-[12px] font-normal text-text-secondary">A new ticket is issued when you save</span>
              </>
            )}
          </Stat>
          <Stat icon={Users} label="Patient category">
            <span className="text-[13.5px] font-medium">
              {context.patientCategory ? PATIENT_CATEGORY_LABEL[context.patientCategory] : "—"}
            </span>
          </Stat>
        </dl>
      </Card>

      {patient.archived && (
        <Notice tone="critical" icon={AlertTriangle} title="This record is archived">
          A visit can't be opened for an archived record.
        </Notice>
      )}
      {alreadyRecorded && (
        <Notice tone="critical" icon={Ticket} title={`Visit ${alreadyRecorded.visitNumber ?? ""} is already open`}>
          {patient.firstName} is in the queue at {facilityName} on ticket {alreadyRecorded.token.tokenCode} (
          {streams.label(alreadyRecorded.token.serviceStream)}, {titleCase(alreadyRecorded.token.status)}). Once that visit is
          finished or cancelled in{" "}
          <Link to="/app/reception/queue" className="font-medium underline">
            Queue management
          </Link>
          , you can add their next visit.
          <Link to={`/app/patients/${patientId}?visitId=${alreadyRecorded.token.visitId}`} className="mt-2 block font-medium underline">
            View this visit
          </Link>
        </Notice>
      )}
      {deskTicket && walkIn && (
        <Notice tone="warning" icon={Ticket} title={`${patient.firstName} already holds ticket ${deskTicket.token.tokenCode}`}>
          They still hold this desk ticket, so the visit is recorded on it. Walk-in ticket {walkIn.token.tokenCode} isn't used.
        </Notice>
      )}

      {!blocked && (
        <>
          {/* Confirm the details with the patient. */}
          <Card className="p-5">
            <div className="mb-4 flex flex-wrap items-start justify-between gap-3">
              <div>
                <h2 className="text-[15px] font-semibold text-text-primary">Confirm their details</h2>
                <p className="mt-0.5 text-[13px] text-text-secondary">Read these back to the patient.</p>
              </div>
              <Link
                to={`/app/patients/${patientId}?edit=contact`}
                className="inline-flex items-center gap-1.5 rounded-lg px-2.5 py-1.5 text-[13px] font-medium text-brand-600 hover:bg-brand-50"
              >
                <Pencil className="size-3.5" aria-hidden /> Update contact details
              </Link>
            </div>
            <dl className="grid gap-x-6 gap-y-3 sm:grid-cols-2 lg:grid-cols-3">
              <Detail label="Title" value={optionLabel(TITLE_OPTIONS, profile?.title)} />
              <Detail label="Name" value={`${patient.firstName} ${patient.lastName}`} />
              <Detail label="Date of birth" value={`${formatDate(patient.dateOfBirth)} (${age} years)`} />
              <Detail label="Sex" value={titleCase(patient.gender)} />
              <Detail label="Gender" value={optionLabel(GENDER_OPTIONS, profile?.genderIdentity) || titleCase(patient.gender)} />
              <Detail label="Identity document" value={identityDocument(patient)} />
              <Detail label="Address" value={fullAddress(patient.address, profile)} wide />
              <Detail label="Contact number" value={patient.contactNumber} />
              <Detail label="Email" value={patient.email} />
              <Detail
                label="Medical aid"
                value={
                  patient.medicalAidProvider
                    ? `${patient.medicalAidProvider}${patient.medicalAidNumber ? ` · ${patient.medicalAidNumber}` : ""}`
                    : "None recorded"
                }
              />
            </dl>
          </Card>

          {/* Stream allocation. */}
          <Card className="p-5">
            <div className="mb-4 flex flex-wrap items-start justify-between gap-3">
              <div>
                <h2 className="text-[15px] font-semibold text-text-primary">Stream allocation</h2>
                <p className="mt-0.5 text-[13px] text-text-secondary">Where the patient waits and why they came.</p>
              </div>
              <p className="flex items-center gap-1.5 rounded-lg bg-surface-sunken px-3 py-1.5 text-[13px] text-text-secondary">
                <CalendarClock className="size-4" aria-hidden />
                {dateTimeFormat.format(now)}
              </p>
            </div>

            <fieldset>
              <legend className="mb-2 text-[13px] font-medium text-text-primary">
                Stream <span className="text-danger-500">*</span>
                {ticket && (
                  <span className="ml-1.5 font-normal text-text-secondary">
                    Ticket {ticket.tokenCode} is for {streams.label(ticket.serviceStream)}. You can choose another stream.
                  </span>
                )}
              </legend>
              {streams.isLoading ? (
                <p className="text-[13px] text-text-secondary">Loading streams…</p>
              ) : (
                <div role="radiogroup" aria-label="Stream" className="grid grid-cols-1 gap-2.5 sm:grid-cols-2">
                  {streams.active.map((s) => {
                    const selected = stream === s.code;
                    const ticketsStream = !!ticket && ticket.serviceStream === s.code;
                    return (
                      <button
                        key={s.code}
                        type="button"
                        role="radio"
                        aria-checked={selected}
                        onClick={() => {
                          setStream(s.code);
                          setSubStreamId("");
                        }}
                        className={clsx(
                          "flex items-center gap-3 rounded-xl border px-3.5 py-3 text-left transition-colors duration-150",
                          "focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-brand-400 disabled:cursor-not-allowed disabled:opacity-40",
                          selected
                            ? "border-brand-500 bg-brand-500/10 ring-1 ring-brand-500"
                            : "border-border-strong bg-surface-raised hover:bg-surface-sunken",
                        )}
                      >
                        <span
                          className="flex size-9 shrink-0 items-center justify-center rounded-lg font-mono text-[17px] font-bold text-white"
                          style={{ backgroundColor: s.colour }}
                          aria-hidden
                        >
                          {s.ticketLetter}
                        </span>
                        <span className="flex min-w-0 flex-1 flex-col">
                          <span className="text-[13.5px] font-semibold text-text-primary">{s.name}</span>
                          {s.description && <span className="text-[12px] text-text-secondary">{s.description}</span>}
                        </span>
                        {ticketsStream && (
                          <span className="shrink-0 rounded-full bg-surface-sunken px-2 py-0.5 font-mono text-[11.5px] font-semibold text-text-secondary">
                            {ticket?.tokenCode}
                          </span>
                        )}
                      </button>
                    );
                  })}
                </div>
              )}
              {showErrors && errors.stream && <p className="mt-1.5 text-[12.5px] text-critical-600">{errors.stream}</p>}
              {newTicketFor && streamInfo && (
                <div
                  role="status"
                  className="mt-3 flex flex-wrap items-start gap-3 rounded-xl border border-warning-500/40 bg-warning-50 p-3.5 text-[13.5px] text-text-primary"
                >
                  <Ticket className="mt-0.5 size-5 shrink-0 text-warning-600" aria-hidden />
                  <div className="min-w-0 flex-1">
                    <p className="font-semibold">
                      New ticket: {streamInfo.ticketLetter}… in place of {newTicketFor.tokenCode}
                    </p>
                    <p className="mt-0.5 text-text-secondary">
                      Saving moves {patient.firstName} to {streamInfo.name} with a new ticket, and cancels ticket{" "}
                      {newTicketFor.tokenCode}. Print the new ticket and take the old one back.
                    </p>
                  </div>
                  <Button
                    variant="secondary"
                    onClick={() => {
                      setStream(newTicketFor.serviceStream);
                      setSubStreamId("");
                    }}
                  >
                    Keep {newTicketFor.tokenCode}
                  </Button>
                </div>
              )}
            </fieldset>

            <div className="mt-5 grid gap-4 sm:grid-cols-2">
              <Select
                label="Sub-stream"
                required={subStreams.length > 0}
                disabled={!stream || subStreams.length === 0}
                placeholder={!stream ? "Choose a stream first" : subStreams.length === 0 ? "None for this stream" : "Select"}
                options={subStreams.map((s) => ({ value: s.id, label: s.name }))}
                value={subStreamId}
                onChange={(e) => setSubStreamId(e.target.value)}
                error={showErrors ? errors.subStream : undefined}
              />
              <Select
                label="Visit type"
                required
                placeholder="Select"
                options={VISIT_TYPE_OPTIONS}
                value={visitType}
                onChange={(e) => setVisitType(e.target.value as VisitType)}
                hint={visitType === "EMERGENCY" ? "An emergency goes to the front of the stream's queue." : undefined}
                error={showErrors ? errors.visitType : undefined}
              />
              <Select
                label="Referred by"
                placeholder="Select"
                options={REFERRAL_SOURCE_OPTIONS}
                value={referredBy}
                onChange={(e) => setReferredBy(e.target.value as ReferralSource)}
              />
              <div>
                <ChoiceChips
                  label="Vital location"
                  required
                  options={FIRST_STOP_OPTIONS}
                  value={firstStop}
                  onChange={setFirstStop}
                  hint={FIRST_STOP_OPTIONS.find((o) => o.value === firstStop)?.hint}
                />
              </div>
              {firstStop === "CONSULTATION" && (
                <div className="sm:col-span-2">
                  {roomsQuery.isLoading ? (
                    <p className="text-[13px] text-text-secondary">Loading consultation rooms…</p>
                  ) : rooms.length === 0 ? (
                    <div role="alert" className="rounded-xl border border-warning-500/40 bg-warning-50 p-3.5 text-[13.5px] text-text-primary">
                      <p className="font-semibold">No consultation rooms are set up for {facilityName}</p>
                      <p className="mt-0.5 text-text-secondary">
                        {isAdmin ? (
                          <>
                            Add them in{" "}
                            <Link to="/app/settings?section=consultation-rooms" className="font-medium text-brand-600 underline">
                              Settings → Consultation rooms
                            </Link>
                            , or send the patient to the vitals room for now.
                          </>
                        ) : (
                          "An administrator adds them in Settings → Consultation rooms. Send the patient to the vitals room for now."
                        )}
                      </p>
                    </div>
                  ) : (
                    <div className="max-w-md">
                      <Select
                        label="Consultation room"
                        required
                        placeholder="Select"
                        options={rooms.map((r) => ({ value: r.id, label: r.description ? `${r.name} — ${r.description}` : r.name }))}
                        value={roomId}
                        onChange={(e) => setRoomId(e.target.value)}
                        hint={`${rooms.length} room${rooms.length === 1 ? "" : "s"} at ${facilityName}`}
                        error={showErrors ? errors.room : undefined}
                      />
                    </div>
                  )}
                </div>
              )}
            </div>
          </Card>

          {save.isError && (
            <Notice tone="critical" icon={AlertTriangle} title="The visit wasn't saved">
              {save.error instanceof ApiError ? save.error.message : "Something went wrong. Try again."}
            </Notice>
          )}

          <div className="flex flex-wrap items-center justify-between gap-3 pb-4">
            <p className="text-[13px] text-text-secondary">
              {newTicketFor && streamInfo
                ? `${deskTicket ? `Records visit ${deskTicket.visitNumber ?? ""}` : "Saves a new visit"} in ${streamInfo.name} and issues a new ticket (${streamInfo.ticketLetter}…) in place of ${newTicketFor.tokenCode}.`
                : deskTicket
                ? `Records visit ${deskTicket.visitNumber ?? ""} on ticket ${deskTicket.token.tokenCode}.`
                : walkIn
                  ? `Saves a new visit on ticket ${walkIn.token.tokenCode}.`
                  : streamInfo
                    ? `Saves a new visit and issues a ${streamInfo.name} ticket (${streamInfo.ticketLetter}…).`
                    : "Saving gives the visit its number and the patient their ticket."}
            </p>
            <Button
              size="lg"
              loading={save.isPending}
              icon={<ClipboardCheck className="size-4" aria-hidden />}
              onClick={() => {
                setShowErrors(true);
                if (!hasErrors) save.mutate();
              }}
            >
              {newTicketFor ? "Save visit & issue new ticket" : ticket ? "Save visit" : "Save visit & issue ticket"}
            </Button>
          </div>
          {showErrors && hasErrors && (
            <p role="alert" className="-mt-4 pb-4 text-right text-[12.5px] text-critical-600">
              {Object.values(errors).filter(Boolean)[0]}
            </p>
          )}
        </>
      )}
    </>
  );
}

function Stat({ icon: Icon, label, children }: { icon: typeof History; label: string; children: ReactNode }) {
  return (
    <div className="border-b border-border-subtle p-4 sm:border-b-0">
      <dt className="mb-1 flex items-center gap-1.5 text-[11.5px] font-medium uppercase tracking-wide text-text-secondary">
        <Icon className="size-3.5" aria-hidden />
        {label}
      </dt>
      <dd className="text-text-primary">{children}</dd>
    </div>
  );
}

function Detail({ label, value, wide }: { label: string; value: string | null | undefined; wide?: boolean }) {
  return (
    <div className={wide ? "sm:col-span-2" : undefined}>
      <dt className="text-[11px] font-medium uppercase tracking-wide text-text-secondary">{label}</dt>
      <dd className="mt-0.5 break-words text-[14px] text-text-primary">{value || <span className="text-text-secondary">—</span>}</dd>
    </div>
  );
}

function Notice({
  tone,
  icon: Icon,
  title,
  children,
}: {
  tone: "warning" | "critical";
  icon: typeof History;
  title: string;
  children: ReactNode;
}) {
  return (
    <div
      role={tone === "critical" ? "alert" : "status"}
      className={clsx(
        "flex gap-3 rounded-2xl border p-4",
        tone === "critical" ? "border-critical-500/40 bg-critical-50" : "border-warning-500/40 bg-warning-50",
      )}
    >
      <Icon className={clsx("mt-0.5 size-5 shrink-0", tone === "critical" ? "text-critical-600" : "text-warning-600")} aria-hidden />
      <div className="min-w-0 text-[13.5px] text-text-primary">
        <p className="font-semibold">{title}</p>
        <div className="mt-0.5 text-text-secondary">{children}</div>
      </div>
    </div>
  );
}

// ---- Saved --------------------------------------------------------------------------

function VisitAdded({ added, facilityName, onAnother }: { added: AddedVisit; facilityName: string; onAnother: () => void }) {
  const streams = useServiceStreams();
  const [printing, setPrinting] = useState(false);
  const colour = streams.colour(added.visit.serviceStream) ?? "var(--color-brand-500)";
  const vitals = added.visit.firstStop === "VITALS";
  const pharmacy = added.token.tokenType === "PHARMACY";
  return (
    <Card className="overflow-hidden" role="status">
      <div className="flex flex-col items-center gap-2 border-b border-border-subtle px-6 py-8 text-center">
        <CheckCircle2 className="size-8 text-success-600" aria-hidden />
        <h2 className="text-[18px] font-semibold text-text-primary">Visit saved</h2>
        <p className="text-[14px] text-text-secondary">
          Visit no. <span className="font-mono text-[16px] font-semibold text-text-primary">{added.visit.visitNumber}</span>
        </p>
        <span
          className="mt-3 rounded-2xl px-8 py-4 font-mono text-[40px] font-bold leading-none tracking-wider text-white"
          style={{ backgroundColor: pharmacy ? "var(--color-brand-600)" : colour }}
        >
          {added.token.tokenCode}
        </span>
        <p className="text-[13px] text-text-secondary">
          {added.replacedTokenCode
            ? `New ticket in place of ${added.replacedTokenCode}: give it to the patient and take the old one back.`
            : added.onDeskTicket
              ? "Recorded on the ticket the desk issued."
              : "Give the patient their ticket number."}
        </p>
        {added.token.priority === "EMERGENCY" && (
          <span className="mt-1 rounded-full bg-critical-50 px-3 py-1 text-[12px] font-semibold text-critical-600">
            Emergency: front of the queue
          </span>
        )}
      </div>
      <div className="mx-6 mt-6"><VisitSmsNotice visit={added.visit} /></div>
      <dl className="grid gap-4 p-6 sm:grid-cols-3">
        <Detail
          label="Stream"
          value={pharmacy ? "Pharmacy" : `${added.streamName}${added.subStreamName ? ` · ${added.subStreamName}` : ""}`}
        />
        <Detail label="Visit type" value={VISIT_TYPE_LABEL[added.visit.visitType]} />
        <Detail label="Clinic" value={facilityName} />
      </dl>
      <div className="mx-6 mb-6 flex items-center gap-3 rounded-xl bg-surface-sunken px-4 py-3 text-[14px] text-text-primary">
        {vitals ? (
          <HeartPulse className="size-5 text-brand-600" aria-hidden />
        ) : (
          <Stethoscope className="size-5 text-brand-600" aria-hidden />
        )}
        <span>
          Next: <span className="font-semibold">
            {pharmacy ? "the pharmacy" : vitals ? "the vitals room" : added.consultationRoomName ?? "consultation"}
          </span>
          {!pharmacy && ` — wait to be called in ${added.streamName}.`}
        </span>
      </div>
      <div className="flex flex-wrap items-center justify-end gap-2 border-t border-border-subtle p-4">
        <Link
          to="/app/reception/queue"
          className="inline-flex h-11 items-center gap-2 rounded-lg px-4 text-[14px] font-medium text-text-secondary hover:bg-surface-sunken hover:text-text-primary"
        >
          <ListOrdered className="size-4" aria-hidden /> Queue
        </Link>
        <Link
          to={`/app/patients/${added.visit.patientId}`}
          className="inline-flex h-11 items-center gap-2 rounded-lg px-4 text-[14px] font-medium text-text-secondary hover:bg-surface-sunken hover:text-text-primary"
        >
          <UserRound className="size-4" aria-hidden /> Patient record
        </Link>
        <Button
          variant="secondary"
          loading={printing}
          icon={<Printer className="size-4" aria-hidden />}
          onClick={() => {
            setPrinting(true);
            void printQueueTicket(added.token.id).finally(() => setPrinting(false));
          }}
        >
          Print ticket
        </Button>
        <Button icon={<UserRoundPlus className="size-4" aria-hidden />} onClick={onAnother}>
          Add another visit
        </Button>
      </div>
    </Card>
  );
}
