# Queue Management & Appointments — Planning Document

Status: **brainstorm / planning only — nothing in this document is built yet** unless
explicitly marked "Already built" below. Written to ground a set of new feature
requests (appointment intake from the website, calling/prioritizing patients,
doctor assignment, printable tickets, a speaker call-out, and an "out and back"
recall scenario) against what already exists in the codebase and what's already
scoped in the BRD backlog (`RECQ` = Reception/Triage/Queue, `APPT` = Appointments
& Scheduling — both modules are already entitled to every tenant by default, per
`OrganizationProvisioningService.SECTOR_DEFAULT_MODULES`, but `APPT` has **zero**
code today).

**Queue-scope decision (2026-09-03): one shared queue per facility.** The
planned queue does not use separate department, station, or counter queues.
Token numbering, ordering, call-next, daily close-out, reconciliation, search,
and the public display are all scoped by `facilityId` and the facility's local
business date. A call may include an optional human-readable destination such
as "Consulting Room 2", but that label does not create another queue or
numbering sequence. Movement to another facility is a referral/new visit, not
an in-queue transfer. This decision supersedes the station/counter assumptions
in RECQ-US-001, RECQ-US-004, RECQ-US-006, and RECQ-US-012; those backlog items
must be revised before implementation.

---

## 1. What's already built (Sprint 2)

### Appointment delivery update (2026-09-22)

The staff appointment slice is now implemented. Earlier statements in this
document that APPT has no code describe the original planning baseline and are
superseded by this update; the remaining APPT backlog is still planned.

- **Settings > Appointments** (`/app/settings?section=appointments`): organization
  administrators set a positive daily visit limit per facility, or explicitly
  choose **No daily limit**. The default is unlimited until configured.
- **Appointments** (`/app/appointments`): reception staff (`Admin Staff`, which
  already has `APPT:MANAGE`) can view a facility's daily diary, search registered
  patients, book, reschedule, and cancel with a reason. Roles with `APPT:VIEW`
  can view the diary without booking controls. Desktop and mobile navigation
  include the page.
- The diary displays booked appointments, the daily limit, and remaining places,
  including a full-day notice. It refreshes every 15 seconds; backend checks are
  authoritative if another receptionist takes the last place first.
- Facility-local dates define capacity. Booking, rescheduling, cancellation, and
  settings updates serialize on the facility row in a database transaction.
  Booking retries reuse a request UUID; changes carry a version to reject stale
  edits. Cancellation releases capacity; same-day rescheduling does not consume
  another place. Lowering a limit preserves existing bookings.
- Migration `V38__appointments.sql` adds appointment storage and the facility
  limit. Settings changes and appointment mutations write audit events.
- Booking now has its own **Appointment date**, **Appointment time**, and
  **Appointment with** controls. Capacity follows the date chosen in the form;
  the diary opens that date after saving. A full diary date does not prevent
  opening the form and choosing another date.
- `V39__appointment_staff.sql` persists an optional assigned staff member.
  Reception can select active staff assigned to the facility (including additional
  facility assignments), see their name in the diary, and change the assignment
  when rescheduling. The backend rejects staff from another facility or inactive
  staff; historical bookings retain the assigned person's name. The lookup
  `GET /api/v1/facilities/{facilityId}/appointment-staff` returns names and
  designations without exposing the admin HR payload. This does not yet enforce
  individual staff availability or overlapping appointment times.
- API: `GET/PATCH /api/v1/admin/appointment-settings[/{facilityId}]` and
  `GET/POST /api/v1/facilities/{facilityId}/appointments`, with
  `POST .../{id}/reschedule` and `POST .../{id}/cancel` commands.
- Verified with real PostgreSQL migration/service tests (including two concurrent
  bookings competing for the last place), controller validation tests, and
  `Frontend/tests/appointments.smoke.mjs` using synthetic browser fixtures.

**Still planned:** online booking, operating-hour/holiday enforcement, resource
slot durations and overlap rules, check-in/appointment-to-visit conversion,
reminders, and additional lifecycle statuses. The implemented statuses are
`CONFIRMED` and `CANCELLED`. This daily appointment limit does not cap walk-in
visits or emergency intake.

| Piece | Where | Notes |
|---|---|---|
| `Visit` entity | `Backend/.../visit/Visit.java` | `id, patientId, facilityId, visitType, serviceStream, visitDateTime, createdByUserId`. No status field — a visit is just the record that spawned a queue token. |
| `QueueToken` entity | `Backend/.../visit/QueueToken.java` | `id, visitId, facilityId, tokenNumber, priority, status, manual, issuedAt, calledAt, issuedByUserId`. |
| `VisitType` | enum | `NEW`, `FOLLOW_UP` |
| `ServiceStream` | enum | `GENERAL`, `CHRONIC_CARE`, `MATERNAL_CHILD`, `OCCUPATIONAL_HEALTH` |
| `TokenPriority` | enum | `NORMAL`, `PRIORITY` — a manual reception flag today, not the TEWS-driven colour triage from RECQ-US-010 |
| `TokenStatus` | enum | `ISSUED`, `CALLED` **only** — no `IN_SERVICE`/`COMPLETED`/`CANCELLED`/`STOPPED` yet |
| Token numbering | `QueueService.nextTokenNumber()` | Count-and-increment of tokens issued today per `facilityId` (not a real sequence — a race-condition trade-off the code accepts). The intended permanent scope is one collision-safe daily sequence per facility. |
| Create visit + auto-issue token | `POST /api/v1/visits` | Atomic: `VisitService.createVisit()` creates the Visit and calls `QueueService.issueAutomaticToken()` in one transaction. Always `NORMAL` priority. |
| Issue a manual token | `POST /api/v1/queue/tokens` | Re-issues a token against an *existing* visit — this is how "Boost to priority" works today, not a separate walk-in intake path. |
| List active queue | `GET /api/v1/queue?facilityId=` | All tokens with `status = ISSUED`, ordered by priority then `issuedAt` (JPQL `CASE WHEN priority='PRIORITY' THEN 0 ELSE 1 END, issuedAt ASC`). Enriched per-row with patient name/MPI (accepted N+1). |
| Call next | `POST /api/v1/queue/call-next?facilityId=` | Takes the head of the ordered active-queue list, calls it, throws `EmptyQueueException` if empty. |
| Frontend queue page | `Frontend/src/queue/QueuePage.tsx` | Facility picker (if >1), "Now serving" card + Call next button, polling table (`refetchInterval: 5000`) of the active queue, per-row "Boost to priority". No search, no ticket printing, no station/counter, no serve/complete/cancel. |
| Start-visit mini-form | `PatientDetailPage.tsx` | Facility / Visit type / Service stream selects → "Issue queue token" → shows the resulting `Token #N` and a link to `/app/queue`. No priority or clinician field at this entry point. |

**Known gap this creates today:** because `TokenStatus` has no `COMPLETED`/`CANCELLED`,
an `ISSUED` token from yesterday that nobody called never leaves the active queue —
it just keeps showing up, forever, mixed in with today's patients. There is currently
no explicit "close out the day" step; RECQ-US-005 is what actually fixes this (see below).

---

## 2. Already-scoped backlog (RECQ / APPT) — not yet built

Pulled from `Docs/Planner Backlog Import - Health Platform v1 (1).csv`. These are
**existing product decisions**, not new ideas — worth building toward rather than
reinventing.

### RECQ (Epic EP-05) remaining stories

| ID | Sprint | Title | Key acceptance criteria |
|---|---|---|---|
| RECQ-US-003 | 3 | Print a queue ticket | Ticket shows token number, facility, optional destination, estimated wait, issue time; revise the backlog's required service-station field |
| RECQ-US-005 | 3 | Complete / stop / cancel a token | Completion records time, leaves active queue; cancel needs mandatory reason + audit; **stopped tokens resume at original priority** — this is the closest existing concept to "patient stepped out" |
| RECQ-US-006 | 3 | Transfer a token to another station | **Superseded for queue scope:** there are no station queues; another facility requires a referral/new visit |
| RECQ-US-007 | 4 | Search the active queue | By token number, name, or MPI |
| RECQ-US-008 | 3 | Capture triage vitals | BP, HR, temp, resp rate, AVPU; range-validated with confirmation |
| RECQ-US-009 | 4 | Capture mobility + urine test results | Part of the same triage assessment |
| RECQ-US-010 | 3 | TEWS auto-score + triage colour | Red=immediate / Orange=10min / Yellow=60min / Green=4hr / Blue=deceased; auto-promotes Red/Orange to queue front; override needs reason + audit |
| RECQ-US-011 | 4 | Live queue display | ≥5s auto-refresh, called-token highlight, **public/no-PII mode shows token numbers only** |
| RECQ-US-012 | 4 | Configure departments/stations/counters | **Superseded for queue scope:** retain facility configuration and optional call-destination labels only |
| RECQ-US-013 | 5 | Waiting-time timestamps across the journey | Registration→triage→consultation→pharmacy; flags if total >120min |
| RECQ-US-014 | 6 | SMS when a patient's turn approaches | Configurable "N tokens ahead" threshold; failure logged, doesn't block the queue |

### APPT (Epic EP-06) — entire module, zero code today

| ID | Title | Key acceptance criteria |
|---|---|---|
| APPT-US-001 | Configure clinic operating hours | Blocks booking outside hours / on holidays |
| APPT-US-002 | Configure appointment duration per service type | |
| APPT-US-003 | Configure treatment stations | Own hours override clinic default |
| APPT-US-004 | Book for a registered patient (staff) | Unregistered patient blocked with a prompt; concurrent double-booking resolves to exactly one winner |
| APPT-US-005 | **Book online (patient/employee)** | Only genuinely open slots shown; immediate confirmation |
| APPT-US-006 | Approve / reschedule / cancel | **Open Item OI-008: is approval even required, or do bookings auto-confirm?** — needs a decision before building |
| APPT-US-007 | Enforce capacity & operating-hours limits | Rejects with next-alternative suggestion |
| APPT-US-008 | Chronic follow-up booking window | Only 25–28 days post-consult offered by default; override needs reason + audit |
| APPT-US-009 | Reminders (SMS + email) | Configurable intervals; SMS opt-out falls back to email |
| APPT-US-010 | **Diary view + "convert appointment to queue token" in one action** | This is the exact mechanism for "appointment visits generated from the website into the platform" |
| APPT-US-011 | No-show / defaulter reporting | Appointments that passed with no linked visit |

---

## 3. Mapping this brainstorm's asks to the above

### 3.1 Appointments created from the website, landing in the platform

**Decision (2026-09-01):** each tenant gets its own patient-facing website —
patients log in and can book **and manage** (view, reschedule, cancel) their
own appointments. This is **APPT-US-005 (online booking) + APPT-US-010
(convert to queue token)**, plus a real patient-identity/login system that
isn't scoped anywhere in the current backlog at all — the BRD's APPT-US-005
only says "As Patient/Employee, book via mobile app," it doesn't specify an
accounts system. Breaking this into its actual pieces:

**a) "Each tenant has their own website" — one app, tenant-scoped, not N
separate deployments.** The literal reading (a genuinely separate site per
clinic) would mean a separate build/deploy/hosting story per tenant, which
doesn't match how the rest of this platform works and would be a real
operational burden as tenants grow. The staff app already solves the "feels
like your own clinic's login" problem without separate deployments —
`/org/:tenantSlug/login` resolves the tenant from the URL path, not from
which app got deployed. Recommendation: **one patient-portal frontend,
tenant-scoped the same way**, presented behind either:
  - a path segment, `https://portal.<platform-domain>/<tenant-slug>/...`
    (fastest to ship, mirrors the existing staff pattern exactly), or
  - a real subdomain, `https://<tenant-slug>.<platform-domain>` (feels more
    like "their own site," costs a bit more — wildcard DNS/TLS, a tenant
    resolution step before the SPA even loads) — and later, a clinic's own
    custom domain (`portal.thisclinic.co.za`) via a CNAME, if that's ever
    wanted; that's a bigger lift (per-tenant TLS certs) and not a v1 concern.

  Either way, the backend side is *already* multi-tenant (`X-Tenant-ID` +
  schema-per-tenant) — this is a routing/presentation decision on the
  frontend, not a new backend architecture.

**b) Patient accounts — a real login, separate from staff login.** A website
visitor isn't a staff member with a tenant JWT, and isn't necessarily an
already-registered `Patient` row either (someone might create a portal
account before ever having a clinic visit on file). Needs its own identity
model:
  - A new `PatientAccount` (or similar) — its own credentials, **linked to**
    a `Patient` row by `patientId`, not the same table. A person can plausibly
    have an account before a `Patient` record exists (first-ever booking) or
    a `Patient` record before an account exists (staff-registered walk-in who
    later signs up for the portal) — the link needs to support both
    directions, matched by ID number at sign-up.
  - Verification: ID number + phone/email OTP is the natural fit for this
    context (SA ID number is already the platform's own identity anchor —
    `SouthAfricanIdNumber.parse()` — so reusing it for account matching is
    consistent, not a new concept).
  - Session/token story: **not** the existing tenant staff JWT (that carries
    staff roles/permissions that make no sense for a patient) or the platform
    operator JWT — a third, narrower token type, patient-scoped, allowed to
    do exactly: view/manage *their own* appointments and nothing else.

**c) "Manage appointment" — the self-service surface.** Concretely: view
upcoming/past appointments, reschedule (subject to APPT-US-006/007's
capacity rules — same "exactly one booking wins" concurrency handling staff
booking needs), cancel (reason optional here, unlike the mandatory
reason APPT-US-006 requires for a *staff*-initiated cancel — a patient
cancelling their own appointment doesn't need to justify it to anyone). A
nice, low-cost addition once someone has an active visit today: let them see
their own live queue position ("Token #12 · 3 people ahead of you"), which
is just a patient-scoped read of data RECQ-US-011's live display already
computes.

**d) Booking → queue handoff, unchanged from before.** `POST
/api/v1/public/appointments` (explicitly outside `/api/v1/admin`, authenticated
by the new patient token from (b), not a staff JWT) runs the same
capacity/hours checks APPT-US-007 specifies. On the clinic side,
**APPT-US-010's diary view "convert to queue token" button** still calls the
*existing* `POST /api/v1/visits` under the hood — a website-originated
appointment lands in the exact same queue a walk-in does, no separate
"online queue" concept needed.

**e) Decision still needed (OI-008):** does a website booking need staff
approval before it's confirmed, or auto-confirm subject to capacity? Given
patients can now see and manage their own bookings directly, auto-confirm
reads as the more coherent experience (a booking that might silently get
rejected hours later after the patient thinks it's set is a worse patient
experience than a same-second capacity check) — but this is still your call,
not decided by this doc.

**f) Security/compliance note.** A public, internet-facing, patient-identity
+ health-adjacent surface is a meaningfully bigger attack surface than the
internal staff app: rate limiting on OTP attempts, session timeouts, and
POPIA-conscious data handling (this codebase's own `.env` comments already
show POPIA/data-residency awareness elsewhere, e.g. `STORAGE_REGION`'s
why-note) all need real attention here — worth its own security review
before this ships, not an afterthought bolted onto APPT-US-005.

### 3.2 Calling patients (incl. "play call patient via speaker")

Call-next (RECQ-US-004) already works. The **speaker announcement** isn't in the
backlog at all — it's a genuinely new idea, and a cheap one:

- **Simplest version, zero new backend work:** use the browser's built-in
  [`SpeechSynthesis` API](https://developer.mozilla.org/en-US/docs/Web/API/SpeechSynthesis)
  on `QueuePage.tsx`. On a successful `callNext` mutation, speak something
  like *"Token 42, please proceed to Consulting Room 2"* through whatever speakers are
  connected to the machine running the queue screen (a kiosk PC wired to the
  waiting-room PA is the realistic deployment). A short chime (`<audio>` blob)
  before the announcement is a nice touch and is standard for this kind of
  system.
- This only works on the device where the queue tab is open — for a real
  waiting-room PA system, that device needs to *be* the one wired to the
  speakers (a dedicated "queue display" kiosk, which RECQ-US-011's live
  display is already heading toward). Worth building the two together.
- Optional nicer version later: pre-recorded professional audio clips per
  language instead of the browser's synthetic voice, or a small local service
  that drives an actual PA system over the network — but that's real
  infrastructure, not a v1 concern.

### 3.3 Prioritizing

Already built as a manual `NORMAL`/`PRIORITY` flag. The backlog's real answer
is **RECQ-US-010's TEWS auto-score** — vitals come in, a triage colour and SLA
come out, Red/Orange auto-promote to the front. Until triage capture
(RECQ-US-008/009) exists, there's nothing to compute TEWS *from*, so US-010
is naturally gated behind US-008. In the meantime, the manual boost is a
reasonable stopgap exactly as it's used today.

### 3.4 Daily-basis queue

Partially true today (token numbers restart daily per facility), but there's
no explicit "close the day" step and the count-and-increment implementation is
not collision-safe. The permanent sequence remains per facility and local day.
The real fix is **RECQ-US-005** — once tokens can be `COMPLETED`/`CANCELLED`,
"today's queue" naturally becomes "today's `ISSUED`/`CALLED`/`IN_SERVICE`
tokens", and yesterday's leftovers stop polluting it. Two implementation
options once that status set exists:
- **Filter by date** in `listActiveQueueView` (only show today's tokens,
  regardless of status) — simple, but silently hides a token someone forgot
  to close out.
- **An end-of-day reconciliation workflow** that flags unresolved tokens and
  requires authorized staff to carry over, complete, or cancel each one with a
  reason. A background job may mark them overdue and notify a supervisor, but
  should not invent a clinical outcome by auto-cancelling them.

### 3.5 Served patients

Same gap as above — needs `TokenStatus.COMPLETED` (or similar) from
RECQ-US-005 ("Professional Nurse marks a token complete... completion records
time and leaves the active queue"). Once that exists, "served today" is just
`COMPLETED` tokens filtered by `issuedAt`'s day, which is also the natural
seed for a daily-served-count stat on the queue page.

### 3.6 Assign a patient to a certain doctor

**Not in the backlog at all** — genuinely new. Because the queue is scoped to
the facility rather than stations, attach an optional `assignedClinicianId` to
the `Visit` (preferred, because the clinical assignment outlives queue status)
or to `QueueToken`. A nurse or authorised queue user can set or change it before
the patient is called; reassignment requires an audit event. The room used for
the call remains an optional display/announcement destination and does not
control ordering. Leave the clinician null when the next available clinician
may take the patient.

### 3.7 Print a queue ticket

This is **RECQ-US-003** exactly. Concrete implementation:

- A dedicated print stylesheet (`@media print`) sized for a thermal ticket
  printer (58mm or 80mm roll — clinics commonly use these), triggered via
  `window.print()` on a minimal print-only view: token number (large),
  facility, service stream, optional destination, estimated wait (once RECQ-US-013 exists to compute
  one; until then, omit rather than show a fake number), issue date/time, and
  maybe a QR code encoding the token ID for a future self-service kiosk to
  scan.
- Print automatically right after a token is issued (both the automatic path
  from `PatientDetailPage`'s "Start visit" and the manual walk-in path), with
  a manual "Reprint ticket" action available from the queue page too, for the
  inevitable jammed/lost ticket.

### 3.8 Scenario: patient went outside and came back

Not explicitly scoped, but **RECQ-US-005's "stopped tokens can resume at
original priority"** is exactly the mechanism this needs. Concrete state
machine addition:

```
ISSUED → CALLED → (no response within N minutes) → MISSED
MISSED → [Recall]  → back into the active queue, same original priority
                      and original issuedAt (so they don't lose their place)
MISSED → [Cancel]  → CANCELLED, reason required, audit-logged
CALLED → [patient arrives, is seen] → IN_SERVICE → COMPLETED
```

- When a nurse calls a token and the patient doesn't appear (a short grace
  window, e.g. 2–5 minutes, configurable), the token flips to `MISSED`
  instead of silently staying `CALLED` forever.
- A `MISSED` token is **not** removed from the queue view — it shows in a
  distinct "missed" state so staff can see who's outstanding.
- **Recall** re-inserts it into the active ordering using its *original*
  `issuedAt` and `priority` (not a fresh timestamp) — so someone who stepped
  out doesn't get penalized by losing their place to people who arrived
  after them. This matches RECQ-US-005's own acceptance criterion almost
  word for word.
- If a patient never comes back at all, staff cancel with a reason (mandatory,
  audit-logged) rather than the token just aging out silently.
- Worth a small policy decision: how many times can a token be
  called→missed→recalled before staff are expected to cancel it outright?
  A soft cap (e.g. 3 recalls) with a warning is a reasonable default, not a
  hard block.

---

## 4. Other functionality worth brainstorming (not asked for directly)

- **WhatsApp instead of/alongside SMS** for turn-approaching and appointment
  reminders (RECQ-US-014, APPT-US-009) — WhatsApp Business API has far higher
  open/delivery rates than SMS in South Africa specifically; worth it being a
  first-class channel option, not just a "maybe later" on top of SMS.
- **Self-service kiosk check-in**: a patient with a booked appointment scans
  the QR code from their reminder (or types their ID number) at a kiosk to
  self-issue their queue token, skipping the reception desk entirely for
  the common case. Builds directly on the ticket-printing + QR idea above.
  Depends on APPT existing first.
- **Estimated wait time display**, shown both on the printed ticket and the
  live queue screen — a simple version can start as
  `(number ahead) × (rolling average consult time for this stream)`, refined
  later once RECQ-US-013's real waiting-time data exists.
- **Clinic-manager analytics dashboard**: patients served/day, average wait,
  no-show rate, busiest hours/service streams — natural once
  COMPLETED/CANCELLED status and RECQ-US-013 timestamps exist. This is the
  eventual home for APPT-US-011's defaulter report too.
- **Facility capacity visibility**: show how many clinicians are currently
  available at the facility so estimated waits can account for parallel
  service, without splitting patients into separate station queues.
- **Accessibility**: the speaker announcement (3.2) already helps low-vision
  patients; consider also a large-print/high-contrast mode for the live
  display (RECQ-US-011), since a waiting room skews toward patients who may
  have vision or reading difficulty.
- **Offline/PA-outage resilience**: if the polling queue page loses
  connectivity, RECQ-US-004's "call next" shouldn't be blocked — worth a
  visible "reconnecting" state rather than a silent stale queue, especially
  once this becomes a live speaker-driving kiosk display.

---

## 5. Data-model changes this implies (rough sketch, not final)

| Change | For |
|---|---|
| `TokenStatus`: add `IN_SERVICE`, `COMPLETED`, `CANCELLED`, `STOPPED`/`MISSED` | RECQ-US-005, §3.4/3.5/3.8 |
| `QueueToken`: `completedAt`, `cancelReason`, `cancelledByUserId` | RECQ-US-005 |
| Optional `Visit.assignedClinicianId` | §3.6; direct assignment without station queues |
| Optional call destination label/configuration | Speaker/display guidance only; does not control queue membership or numbering |
| New `Appointment` entity: `id, patientId, facilityId, assignedClinicianId?, serviceStream, scheduledAt, durationMinutes, status (REQUESTED/CONFIRMED/CANCELLED/COMPLETED?), source (STAFF/ONLINE), cancelReason?, createdByUserId?` | Entire APPT module |
| New `ClinicOperatingHours`, `AppointmentDurationConfig` entities | APPT-US-001/002 |
| `TriageAssessment` entity: vitals fields, TEWS score, colour, capturedByUserId, capturedAt | RECQ-US-008/009/010 |
| New `PatientAccount` entity: `id, patientId? (nullable — see §3.1b), idNumber, email?, phone?, passwordHash?, otpSecret?, status, createdAt` — its own login, its own narrow patient-scoped token, never a tenant staff JWT | §3.1b, patient portal |



### 5.1 Recommended queue state machine

Treat status changes as controlled commands, not arbitrary field updates. A practical
state machine is:

```text
ISSUED -> CALLED -> IN_SERVICE -> COMPLETED
   |         |          |
   |         +-> MISSED  +-> STOPPED
   |                |          |
   |                +-> ISSUED <-+
   +-----------------------------> CANCELLED
```

Rules that should be enforced in the service layer and covered by tests:

- Every transition records `occurredAt`, `performedByUserId`, source status,
  target status, and an optional/required reason in an append-only
  `QueueTokenEvent` table. The token row keeps the current snapshot for fast reads.
- `CANCELLED` and `COMPLETED` are terminal. Reopening one creates a new token linked
  with `previousTokenId`; it must not rewrite history.
- `STOPPED` means service began and was temporarily interrupted. `MISSED` means the
  patient did not answer a call. They are operationally different and should not be
  represented by one status.
- Resume preserves the patient's clinical priority class and original arrival time,
  as RECQ-US-005 requires. It does **not necessarily restore the exact former list
  position**: TEWS escalation and other higher-acuity patients must still win.
- Calling, completing, cancelling, stopping, and resuming require an
  optimistic-lock version (or an atomic conditional update) so two workstations
  cannot successfully transition the same token at once.
- `call-next` must claim exactly one eligible token transactionally. A database lock
  such as `FOR UPDATE SKIP LOCKED`, or an equivalent atomic update, is required when
  multiple staff devices can call concurrently within one facility.

### 5.2 Queue ordering policy

Define ordering once as a server-side policy and return an explicit `position` from
the API. Do not duplicate this logic in the browser. Recommended precedence:

1. Emergency/triage acuity and its SLA deadline.
2. Approved manual override, with mandatory reason and audit event.
3. Appointment check-in policy (if appointments receive a bounded grace window).
4. Original arrival/issue time.
5. Stable token ID as the final tie-breaker.

The product still needs a decision on whether appointments join the same FIFO queue
at check-in or receive a time-window advantage. Appointment time alone must never
override clinical acuity. Show staff *why* a patient is ahead (for example, "Orange
TEWS" or "manual escalation") rather than presenting unexplained reordering.

### 5.3 Appointment integrity and capacity model

An appointment is not just a timestamp. Before implementation, define:

- `startsAt` and `endsAt` as timezone-aware instants, plus the facility timezone
  used to render and calculate local operating dates. Never derive "today" from the
  application server's timezone.
- The booked resource: facility + service type and, where applicable, station,
  clinician, room, or capacity pool. Capacity checks must use the same resource
  definition used to generate available slots.
- A database-backed collision guarantee. Availability lookup is advisory; the
  booking transaction must lock the slot/capacity row or enforce a uniqueness /
  non-overlap constraint so concurrent requests cannot overbook it.
- An idempotency key on create, reschedule, cancel, check-in, and appointment-to-token
  conversion. Retries must return the original result rather than create duplicate
  appointments, visits, or queue tokens.
- A one-to-one link from appointment to the visit/token produced at check-in, with a
  uniqueness constraint. Conversion must be atomic.
- Separate statuses such as `REQUESTED`, `CONFIRMED`, `CHECKED_IN`, `IN_PROGRESS`,
  `COMPLETED`, `CANCELLED`, and `NO_SHOW`. Derive no-show only after the configured
  grace period, not merely when `scheduledAt` passes.
- Rescheduling as an auditable operation that atomically releases the old slot and
  reserves the new one. Store cancellation/no-show reason codes separately from
  free-text notes for reporting.

Recurring operating hours, dated closures/holidays, station overrides, clinician
leave, and temporary capacity changes should feed one availability service. Both
staff and public booking APIs must call that service so they cannot disagree about
which slots are open.

#### 5.3.1 Daily appointment limit in Settings

**Implemented requirement (2026-09-22; staff booking slice):** add
**Settings > Appointments > Daily visit limit**. An organization administrator
sets the maximum number of appointments allowed for a day. Once the count
**reaches** that limit, receptionists cannot book another appointment for that
date. For example, a limit of 50 allows booking number 50 and rejects number 51.
This extends APPT-US-007 and must ship with the staff booking flow, not as a
settings field that appears to enforce a limit before booking exists.

Implemented capacity rules (additional lifecycle states apply when introduced):

- Store a positive whole-number limit per facility, managed from organization
  Settings. Each facility's local appointment date has its own count. This follows
  the existing facility-based capacity model; it is not a count of bookings made
  today for appointments on other dates.
- Provide an explicit **No daily limit** option for facilities that have not
  configured a cap. Do not interpret an empty value or zero ambiguously; reject
  negative, fractional, and invalid values.
- Count appointments in `REQUESTED`, `CONFIRMED`, `CHECKED_IN`, `IN_PROGRESS`,
  `COMPLETED`, and `NO_SHOW` states against their scheduled date. Cancellation
  releases capacity. Checking in or completing an appointment does not free a
  second booking place, and converting it to a visit must not count it twice.
- This setting limits scheduled appointments. Walk-in visit intake remains a
  separate policy; do not block emergency or walk-in registration by treating
  this as a cap on all `Visit` records.
- Show receptionists **Booked / Daily limit / Remaining** for the selected
  facility and appointment date. At capacity, disable booking and display:
  "Daily appointment limit reached (50 of 50). Choose another date."
- Enforce the same rule in the backend booking transaction, including staff
  bookings, future online bookings, and rescheduling into a full date. A disabled
  button alone is insufficient. Return a clear capacity conflict and refresh
  availability if another receptionist takes the last place first.
- Reserve capacity atomically using a database lock or equivalent guarantee.
  Two requests competing for the last place must produce exactly one booking.
  An unsuccessful reschedule must preserve the original appointment. Moving an
  appointment within the same date must not consume another daily place.
- Only organization administrators may change the setting; receptionists may
  view capacity but cannot raise or bypass it. Audit changes with the actor,
  facility, previous limit, new limit, and timestamp.
- Lowering the limit below an already-booked day's count preserves those
  appointments and blocks additional bookings until the count falls below the
  limit. Explain this effect in Settings before saving; never cancel existing
  appointments automatically.

Acceptance checks for delivery:

1. An administrator can save and reload a valid daily limit; invalid values and
   unauthorized updates are rejected by the server.
2. With a limit of 50 and 49 counted appointments, one more booking succeeds;
   the next is rejected, including through a direct API request.
3. Concurrent requests for the last place cannot exceed the configured limit.
4. Different dates and facilities have independent capacity, calculated in the
   facility timezone rather than the browser or server timezone.
5. Cancellation frees one place; check-in, completion, no-show, retries, and
   appointment-to-visit conversion do not incorrectly free or duplicate places.
6. A reschedule into a full date fails without losing the original booking;
   a same-date change at capacity remains possible without double counting.
7. Lowering a limit preserves existing bookings, and the booking UI explains
   when a selected day has reached or exceeded the new cap.

### 5.4 Public booking security and privacy

The public flow needs a tenant/facility-safe boundary before it is exposed:

- Resolve the tenant from an opaque public clinic identifier, never a caller-supplied
  schema or tenant ID. Apply tenant scoping on every lookup and write.
- Do not reveal whether an ID number, MPI, or phone number exists before successful
  verification. Use neutral responses to prevent patient enumeration.
- OTP challenges need short expiry, attempt limits, resend throttling, rate limits,
  abuse monitoring, and hashed challenge storage. Do not place ID numbers or OTPs in
  URLs, analytics, or application logs.
- Collect the minimum necessary information, state the purpose, capture communication
  consent separately from care/booking consent, and define retention/deletion rules
  with the privacy/compliance owner (including POPIA review).
- Public confirmation pages and reminders should use a non-guessable booking
  reference and avoid sensitive clinical detail on lock screens or shared devices.

### 5.5 Operational resilience and observability

- Replace count-and-increment token numbering before concurrent rollout. Use a
  database-managed per-facility/per-local-date counter with a unique
  constraint and retry on conflict. The display number may reset daily; the token UUID
  remains the permanent identity.
- Do not silently hide or automatically cancel yesterday's unresolved tokens. Present
  an opening/closing reconciliation list so authorized staff explicitly carry over,
  complete, or cancel each token with a reason. An automated job may flag them as
  overdue, but should not invent a clinical outcome.
- Use server-sent events or WebSockets for the live display when practical, with
  polling as a fallback. Display `last updated`, stale/reconnecting state, and prevent
  call/transition actions against a known-stale snapshot.
- Speaker announcements should be driven by durable call events with an event ID.
  The kiosk acknowledges playback and deduplicates reconnect/retry events, avoiding
  repeated announcements. Provide replay, mute, volume test, language, and text-only
  fallbacks.
- Track queue depth, oldest wait, SLA breaches, transition failures, duplicate-call
  conflicts, booking conflicts, no-shows, notification delivery, and kiosk freshness.
  Alerts must contain token/appointment references, not patient names or identifiers.

### 5.6 Minimum authorization rules

Create a permission matrix before wiring buttons. At minimum, distinguish who may
issue a token, capture/override triage, call, assign a clinician, complete,
stop/resume, cancel, reprint, configure facility queue settings/hours, and view operational reports.
The backend must enforce these permissions; hiding UI controls is not authorization.
Cancellation, clinical-priority override, clinician reassignment, and configuration
changes require an audit event with actor, facility, reason, timestamp, and correlation
ID.

### 5.7 Definition of done for the core flow

The first production-capable slice should prove all of the following:

- Two simultaneous `call-next` requests never return the same token.
- Two simultaneous bookings for the final slot yield one success and one clear
  conflict with suggested alternatives.
- Retrying visit creation or appointment check-in does not issue a second token.
- Facility-local midnight and daylight/timezone boundaries produce the correct daily
  token sequence and appointment diary date.
- A stopped or missed token can resume without losing clinical priority, while a more
  acute patient still moves ahead.
- Every transition and override is traceable, tenant-scoped, and rejects an
  unauthorized role.
- The public booking flow resists identifier enumeration and rate-limit abuse.
- The queue screen clearly indicates stale data and recovers without duplicate call
  or speaker events.
- Public displays, tickets, logs, metrics, and alerts expose no unnecessary PII.

---

## 6. Suggested build order

Order by safety and dependency while still delivering usable slices early:

0. **Foundation hardening before expanding usage:** transactional `call-next`,
   collision-safe daily numbering, optimistic locking, `QueueTokenEvent`,
   permission checks, facility-local date handling, and idempotency. Land these
   with the next status work so concurrent use is safe.

1. **RECQ-US-005** (complete/cancel/stop + resume) — unblocks "served
   patients", "daily queue" hygiene, and the out-and-back scenario all at
   once; it's the single highest-leverage gap.
2. **RECQ-US-003** (print ticket) + the **speaker call-out** — both are
   self-contained, no new entities, immediately useful, good next win.
3. **Facility queue configuration** — collision-safe per-facility daily
   numbering, timezone, operating hours, optional call destinations, speaker
   settings, and direct clinician assignment (§3.6). Revise RECQ-US-012 and
   retire station-transfer requirements before this work starts.
4. **APPT foundation + US-001/002/003/004/007/010** (shared availability,
   resource/capacity model, collision protection, staff booking, diary, and
   atomic idempotent conversion to a visit/token) — prove the internal path
   before exposing it publicly.
5. **Patient portal foundation + APPT-US-005** (online booking) — once the
   internal flow is trustworthy, build the `PatientAccount` identity/login
   piece (§3.1b, §5 table) alongside the tenant-scoped portal frontend
   (§3.1a) and expose the public surface through it; resolve OI-008
   (approval vs. auto-confirm) and complete the public privacy/threat
   review (§5.4) before this ships.
6. **RECQ-US-008/009/010** (triage vitals + TEWS) — bigger clinical/compliance
   surface, reasonable to tackle once the operational basics above are solid.
7. Everything else (search, live public display, SMS/WhatsApp reminders,
   waiting-time analytics, defaulter reporting) roughly in backlog order,
   slotting in wherever priorities shift.

---

## 7. Open questions for you

- **OI-008**: should a website-booked appointment need staff approval, or
  auto-confirm subject to capacity?
- Doctor assignment: should the optional direct assignment live on `Visit`
  (recommended) or `QueueToken`?
- Recall cap for missed tokens: soft warning at N recalls, or no limit?
- Speaker announcement: is there an actual PA system to integrate with
  eventually, or is "browser TTS on the kiosk screen's own speakers" the
  real target for the foreseeable future?
- ~~Public booking surface: standalone site/widget, or embedded into an
  existing clinic website?~~ **Resolved (2026-09-01): a dedicated per-tenant
  patient website with login and appointment management** — see §3.1.
  Still open underneath that decision:
  - Path-based tenant resolution (`portal.<domain>/<tenant-slug>`, matches the
    existing staff-login pattern, cheapest to ship) vs. subdomain-based
    (`<tenant-slug>.<domain>`, feels more like "their own site," costs more
    up front) — or a custom domain per clinic eventually?
  - Patient account provisioning: auto-created with an activation
    link/SMS at registration time (mirrors how staff accounts already work,
    per `DevSeedDataRunner`'s captured-email pattern), pure self-service
    sign-up matched against records by ID number, or both?
