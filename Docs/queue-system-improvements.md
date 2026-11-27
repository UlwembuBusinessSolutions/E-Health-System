# Queue System Improvements — Brainstorm

Status: **brainstorm — for review, nothing here is built yet.**

**Implemented update — 26 November 2026:** overnight continuity supersedes the
original daily cutoff/carry-over proposals below. The live queue includes all
unfinished `ISSUED`, `CALLED`, and `MISSED` tickets from earlier days. They keep
their original ticket, visit number, issue time, and priority until staff complete
or cancel them. Daily numbering still resets for newly issued tickets. The queue
shows the full issue date and a **Carried forward** label to distinguish older
tickets with the same daily number.

Selecting a past date filters by the original issue date, and unfinished tickets
remain actionable. Older completed/cancelled tickets stay in history. Missed
tickets may be reactivated across midnight with a reason; a cancelled ticket may
only be reactivated on its issue day. **Add / view visit** reuses an open desk
ticket, or links to its already-recorded visit, rather than creating a second
visit. Walk-ins from earlier days remain available for registration.

Regression check: issue a ticket before midnight in the facility's timezone;
after midnight verify it remains in the live queue, can be called/completed, and
keeps its number when adding its visit. Verify yesterday's completed/cancelled
tickets do not carry forward. Automated coverage: `QueueOvernightTest`,
`QueueOvernightRepositoryTest` (PostgreSQL, isolated disposable schema), and
`AddNewVisitTest`.

Scope: just the walk-in queue mechanics — daily reset, prioritizing, the
"patient stepped out and came back" case, list + search, and the speaker
call-out. Appointments and the patient portal are a separate, larger
initiative already covered in [`queue-appointments-plan.md`](queue-appointments-plan.md);
this file is deliberately narrower so it can be built and shipped on its own.

Grounded in what already exists today (per the fuller plan doc, §1):
`QueueToken(id, visitId, facilityId, tokenNumber, priority, status, manual,
issuedAt, calledAt, issuedByUserId)`, `TokenStatus{ISSUED, CALLED}` only,
`TokenPriority{NORMAL, PRIORITY}`, and token numbers that count-and-increment
per facility per day with no real reset step. Everything below is written
against that starting point, not a clean slate.

---

## 1. Daily-manner queue

- **Explicit end-of-day close-out.** Nothing today ever removes a token from
  "active" — an `ISSUED` token from yesterday just keeps showing up mixed in
  with today's patients. Needs `COMPLETED`/`CANCELLED` statuses (see §3) plus
  either a date filter on the active-queue query or a real reconciliation step.
- **Reconciliation over silent auto-cancel.** At open (or close), surface any
  token still unresolved from a prior day and require a staff member to
  explicitly carry it over, complete it, or cancel it with a reason. A
  background job can flag these as overdue for a supervisor — it should not
  invent an outcome on its own.
- **Facility-local "today."** Compute the daily boundary from the facility's
  timezone, not the app server's. A clinic near a timezone edge or during a
  DST change is exactly when a server-local "midnight" bug shows up.
- **One collision-safe sequence per facility and local day.** The queue does
  not split into station/counter queues. Concurrent issuers at the same
  facility share the sequence, backed by a database uniqueness guarantee.
- **Ticket number vs token identity.** The human-facing number (`T-014`) can
  and should reset to 1 each day; the underlying token ID stays permanent so
  history, search, and audit trails never collide across days.
- **Daily counters as a byproduct**, not a separate feature: once
  `COMPLETED`/`CANCELLED` exist, "served today" / "no-shows today" fall out of
  filtering by status + day for free — worth surfacing on the queue page.

## 2. Ability to prioritize

- **Beyond binary.** Today's `NORMAL`/`PRIORITY` flag works as a stopgap, but
  a real clinic wants tiers: emergency, urgent (elderly / pregnant / visibly
  unwell), and normal — which lines up with the triage-colour model
  (Red/Orange/Yellow/Green) already scoped elsewhere in the backlog.
- **Reason + audit on every manual override.** A nurse bumping someone to the
  front should have to say why, and it should be logged — both for
  accountability and so a later dispute ("why was I skipped?") has an answer.
- **Show the *why*, not just the reorder.** Staff (and ideally a public
  display) should see a small badge like "Orange · fast-tracked" or "Manual
  boost — [reason]" next to a token that jumped the line, instead of the list
  silently reordering with no explanation.
- **One ordering policy, computed once, server-side.** Precedence suggestion:
  clinical acuity → approved manual override → original arrival time → token
  ID as a final tiebreak. Compute it in one place and have the API return an
  explicit position rather than letting the frontend re-derive ordering.
- **Auto-promotion for the most acute tier** (e.g. Red/Orange triage) straight
  to the front, with override still possible but logged.
- **Boost action on each eligible waiting token.** Boosting changes the
  existing token; it must never issue a duplicate token for the same visit.
  The user selects a common reason first (Clinical concern, Elderly patient,
  Pregnancy, Disability/mobility assistance, Young child, Returned after a
  missed call, or Clinician request). Selecting **Other** reveals a required
  free-text reason. Store both the reason code and optional note in the event
  log, together with the old and new priority.

## 3. Out-and-back (patient steps out and returns)

Concrete state addition on top of today's `ISSUED → CALLED`:

```
ISSUED → CALLED → (patient responds) → IN_SERVICE → COMPLETED
             |
             +→ (no response within grace window) → MISSED
                     |
                     +→ [Recall] → back into the active queue,
                     |             SAME original priority + issuedAt
                     |             (no penalty for stepping out)
                     +→ [Cancel] → CANCELLED (reason required, audited)
```

- **Configurable grace window** (e.g. 2–5 minutes) before a called-but-absent
  token flips to `MISSED` instead of sitting in `CALLED` forever.
- **`MISSED` stays visible**, not hidden — shown in a distinct state so staff
  can see at a glance who's outstanding and recall them when they walk back in.
- **Recall preserves original place**, not a fresh timestamp — someone who
  stepped out to take a call or use the bathroom shouldn't lose their spot to
  people who arrived after them. A more acute patient can still be ahead; a
  later arrival should not be.
- **Soft cap on repeat misses** (e.g. 3 recall cycles) — a gentle warning
  nudging staff toward cancelling rather than a hard block, since legitimate
  reasons for stepping out repeatedly do happen (e.g. sent to pay, sent to
  drop a sample).
- **`MISSED` vs `STOPPED` are different things** — `MISSED` is "didn't answer
  the call," `STOPPED` is "service began and was paused" (e.g. sent for an
  urgent lab mid-consult, then returns to the same doctor). Worth keeping as
  two distinct statuses rather than one, since they resume differently.

## 4. Queue list + search

- **Search by token number, patient name, or MPI number** — the three things
  a staff member actually has in hand when someone asks "have you seen my
  patient / where's ticket 12."
- **Filter by status** (Waiting / Called / Missed / In service / Completed /
  Cancelled) and by priority tier. Status chips should show counts and may be
  combined, for example **Called + Completed**. "All statuses" remains
  available for supervisors and history review.
- **Filter by facility-local business date.** Default to Today, with Previous
  day / Next day controls and a date picker so staff can view tickets from an
  earlier day. Future dates return an empty queue rather than today's data.
- **Paginate on the server.** Default to 25 rows per page, allow 25/50/100,
  and return `page`, `pageSize`, `totalElements`, and `totalPages`. Reset to
  page 1 whenever search, status, priority, facility, or date changes.
- **Show the computed position and the "why ahead" badge** from §2 in the same
  row, not just token number and name.
- **Per-token Call action.** In addition to **Call next**, an authorised user
  can call a specific eligible waiting token from its row. Calling a token
  that is not next is treated as an ordering override: require the same common
  reason picker (including **Other → required free text**) and audit who bypassed
  the normal order. A `CALLED` row exposes **Replay call**, which announces it
  again without changing its status or original call timestamp.
- **Controlled Reactivate action.** A same-day `MISSED` or `CANCELLED` token
  may be returned to `ISSUED` by an authorised user with a required reason.
  `COMPLETED` tokens are immutable and cannot be reactivated. A prior-day token
  must use the explicit carry-over flow, receiving today's display number while
  retaining a link to the original token; it must not silently re-enter today's
  queue under yesterday's number.
- **Keep it live** — polling is fine for v1 (5s, as today), but flag staleness
  visibly ("last updated 12s ago… reconnecting") rather than letting the list
  silently go stale, especially once it's also driving the speaker.
- **A separate public/no-PII view** for a waiting-room screen — token numbers
  and status only, no names, no MPI, for anyone who can see the display.

## 5. Call using the speaker

- **Cheapest version, no new backend infrastructure:** trigger the browser's
  built-in `SpeechSynthesis` API on a successful "call next," e.g. *"Token 42,
  please proceed to Consulting Room 2,"* plus a short chime first. The room is
  an optional destination label, not a separate queue. Runs through
  whatever speakers are attached to the device showing the queue screen — in
  practice, a dedicated kiosk PC wired into the waiting-room PA.
- **Make the call event durable, not fire-and-forget.** If the kiosk reloads
  or reconnects mid-shift, it should be able to tell "have I already announced
  this one" so patients don't get skipped or double-announced.
- **Controls that matter in a real waiting room:** replay-last-call, mute,
  a volume test, and a text-only fallback (the on-screen display already
  showing the number) for when audio isn't practical.
- **Call from the token row.** Both **Call** and **Replay call** publish the
  same durable announcement event used by **Call next**, so the speaker and
  public display behave consistently regardless of where the action started.
- **Language.** If the clinic serves a multilingual population, the
  announcement language should be configurable per facility, not hardcoded.
- **Later, not v1:** pre-recorded professional voice clips instead of
  synthetic TTS, or a small networked service that drives an actual PA system
  rather than relying on one browser tab's speakers.

---

## Cross-cutting, worth deciding early

- **Transactional call-next.** Two staff hitting "call next" at the same
  moment must never both get the same token — needs a real DB-level claim
  (row lock or atomic conditional update), not a read-then-write from the app.
- **Append-only event log.** Every status transition (called, missed, recalled,
  completed, cancelled, priority override) recorded with who/when/why, even
  though the token itself only needs to carry its current state.
- **Permission matrix.** Decide up front who can call, override priority,
  recall, cancel, and reconfigure — and enforce it server-side, not just by
  hiding buttons in the UI.
- **Estimated wait time** on both the printed ticket and the live display —
  simple v1: `(people ahead) × (rolling average service time)`.

## Suggested build order

1. **Expand `TokenStatus`** to add `IN_SERVICE`, `COMPLETED`, `CANCELLED`,
   `MISSED`, `STOPPED` — this single change unblocks daily hygiene (§1),
   "served today" counts, and the entire out-and-back flow (§3).
2. **Search, status/date filters, and server-side pagination** on the queue
   list endpoint — self-contained and immediately useful.
3. **Recall + controlled reactivation** (§3/§4) on top of the new statuses.
4. **Multi-tier priority, reason picker, per-token call, and "why ahead"
   display** (§2/§4).
5. **Speaker call-out** (§5) — standalone, no new entities, pairs naturally
   with the live/public display work in §4.

## Open questions

- How many missed→recall cycles before staff are *expected* to cancel — soft
  warning only, or an eventual hard stop?
- Is there an existing waiting-room PA system to integrate with, or is
  "browser TTS through a kiosk's own speakers" the realistic target?
- Does every facility need multilingual announcements, or is this a
  per-facility opt-in?
- Should the public display exist before or alongside the speaker call-out —
  they reinforce each other but don't strictly depend on one another.
