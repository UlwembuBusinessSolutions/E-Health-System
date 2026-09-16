# Patient flow: vitals, diagnosis, pharmacy and ticket closure

Status: **workflow design with recommended implementation decisions; not yet implemented**.
Date: 8 September 2026. Decisions updated: 9 September 2026.

## 1. Recommended approach

Keep one patient visit throughout the journey. The patient keeps a recognisable ticket
number, while staff see the stage, destination and person responsible for the next step.
Vitals, consultations, prescriptions and dispensing records all belong to that visit.

**Saving vitals completes the measurement task. It does not complete the consultation,
close the ticket, or discharge the patient.** Similarly, a prescription being created
does not mean medication has been dispensed.

Separate three concepts:

| Concept | Meaning | Example |
|---|---|---|
| Visit | The patient's overall encounter | Open until the agreed work for this encounter is resolved |
| Queue stage | Where the patient is waiting or being attended to | Waiting for consultation, in pharmacy |
| Clinical record | What was observed, assessed, prescribed or supplied | A signed consultation or a dispensing event |

Queue urgency and queue stage should also be separate. A triage colour describes
priority; it does not say whether the patient is waiting for a nurse or a pharmacist.

## 2. Suggested patient journey

```mermaid
flowchart TD
    A[Check in: open visit and issue ticket] --> B[Waiting for vitals]
    B --> C[Capture vitals and review triage]
    C --> D[Waiting for consultation]
    C --> E[Immediate clinical handover]
    E --> F[Consultation]
    D --> F
    F --> G[Record assessment, diagnosis and plan]
    G --> H{What is needed next?}
    H -->|Medication| I[Release prescription to pharmacy]
    I --> J[Pharmacy review and dispensing]
    J -->|Clarification needed| F
    J -->|Medication supplied or exception resolved| K[Ready to finish visit]
    H -->|No further on-site work| K
    H -->|Investigation or procedure today| L[Perform task and return for review]
    L --> F
    H -->|Referral or transfer| M[Arrange and document handover]
    M --> K
    K --> N[Confirm outcome and close visit and ticket]
```

This is the usual path, not a compulsory sequence for every patient. Staff must be
able to document an emergency handover, an appropriate bypass, or additional work
without inventing completed steps. Emergency care must not wait for form completion.

## 3. Where this belongs in the interface

Use the patient page as the shared workspace, with the active visit clearly identified
by facility, date, ticket number and status. Keep patient identity visible throughout.

| Area | Recommended content |
|---|---|
| Overview | Current stage, latest vitals, triage colour, observation time, next action and active tasks |
| Vitals tab | Full measurement history, repeat readings, corrections, detail and print |
| Consultation tab | History, examination, assessment, diagnoses, investigations and treatment plan |
| Medication tab | Prescriptions, pharmacy status, supplied quantities and unresolved items |
| Visits tab | Previous encounters, their outcomes and records |

Keep the **vitals card on Overview**, with a compact latest-reading summary and a
**Take vitals / Repeat vitals** button. Expand capture only when requested. The
dedicated **Take Vitals** page remains the nurse's worklist and opens the selected
patient's active visit with capture ready.

Suggested progress strip:

`Vitals → Consultation → Pharmacy (if required) → Complete`

Show stages as waiting, in progress, done, or not required. Never show pharmacy as
done simply because it was not needed. Extra tasks should appear beneath the strip
with their owner and destination rather than forcing every case into four boxes.

Use icons with text: heart/pulse for vitals, stethoscope for consultation, pill for
pharmacy, clipboard/check for completion. Include written status labels so colour or
icons alone never carry the meaning.

## 4. Vitals and handover

**Owner:** authorised nurse or clinician.

1. Select the patient from the vitals worklist and confirm the active visit.
2. Capture observations, presenting complaint and relevant investigations.
3. Review the triage assessment and final priority.
4. Save the reading and hand the patient to the next service.

Recommended primary action: **Save & send to consultation**. On success, show the
destination and ticket number, for example: “Vitals saved. Ticket 042 is waiting for
consultation.” Offer **Save reading only** for reassessment or an interrupted intake.

The combined action must save and route reliably. If routing fails, show that vitals
were saved and offer a handover retry; never ask staff to repeat the measurements or
silently leave the patient in no queue. A retry must not create a second reading.

For repeat vitals, **Save repeat reading** creates a new assessment and keeps the
current workflow stage. A repeat during pharmacy review must not automatically send
the patient back to the start of consultation. Escalation/handover is a separate action.

The clinician's worklist should show ticket number, patient identity, complaint,
triage priority, time waiting for consultation, and the age of the latest reading.
Track stage waiting time separately from total time since check-in.

## 5. Consultation and diagnosis

**Owner:** the clinician responsible for the consultation.

The clinician selects **Call patient**, then **Start consultation** when the patient
arrives. Calling is not proof that a consultation happened. Starting assigns the
consultation to that clinician and prevents another person from starting the same
task concurrently without an explicit handover.

The consultation screen should provide:

- Presenting complaint and latest vitals, with access to earlier readings.
- Relevant history, current medicines and allergy information. Distinguish “unknown”
  from “no known allergies”; these fields need their own capture workflow.
- Examination findings and clinical notes.
- One or more diagnoses, with primary/secondary designation and provisional/confirmed
  certainty. Permit a symptom-based assessment when a definitive diagnosis is not available.
- Investigations or procedures requested and results reviewed.
- Treatment, prescription, referral, follow-up and patient instructions.

Use **Save draft** while working. Use **Sign & choose next step** to complete the
consultation record. Draft diagnoses and draft prescriptions must not appear as
final orders in pharmacy. Signing records the author and time; later changes become
linked amendments rather than silently replacing the signed assessment.

Do not make a prescription mandatory to finish a consultation. Suggested outcomes:

| Choice | Result |
|---|---|
| Send to pharmacy | Release signed prescription(s); create pharmacy work |
| Continue with investigation/procedure | Keep visit open and assign the next task |
| Finish without medication | Move to completion review if nothing else is pending |
| Refer / transfer | Start a documented handover and record the intended destination |

If essential information has not been captured, show what is missing and the relevant
action. An authorised bypass requires a reason; never fill missing clinical information
with default normal findings just to let a form proceed.

## 6. Prescription and pharmacy handover

**Owner before release:** authorised prescriber. **Owner after receipt:** authorised
pharmacy staff, with clarification routed back to the prescriber.

The prescription should be linked to both the visit and the signed consultation.
Each item should describe medicine, formulation/strength, dose, route, frequency,
duration, quantity and patient instructions. Current fields are more limited; expanding
them is part of the proposed work, not an existing capability.

Pharmacy sees released orders only, grouped by patient visit, with a drill-down into
individual prescriptions. One visit may have multiple prescriptions; resolving one must
not hide other outstanding orders.

Suggested pharmacy actions:

| Action | Expected behaviour |
|---|---|
| Start pharmacy review | Claim the work and show who is attending to it |
| Request clarification | Record the question and notify the responsible clinical worklist; no false dispensing |
| Record dispensing | Record what was actually supplied for each item, by whom and when |
| Record partial supply / unavailable item | Keep the remaining quantity and resolution visible |
| Finish pharmacy step | Confirm instructions provided and that each item has a recorded outcome |

A pharmacy query should pause the affected order and preserve the patient's place.
The prescriber responds through an amendment or replacement order where necessary.
Changes after release must be visible to pharmacy, with acknowledgement if already
under review. A cancelled order must no longer be actionable for dispensing.

**Partial dispensing cannot be represented as fully dispensed.** Store quantities per
item and cumulative supply, with a reason and plan for anything outstanding. Do not
permit duplicate retries to increase the supplied quantity or allow supply beyond
the authorised quantity.

## 7. When should the ticket close?

Recommended rule: **finish a station when its work is done; close the visit and its
overall ticket when all required on-site work has a recorded outcome.**

For a simple medication visit, the sequence is:

`Consultation signed → Pharmacy completed → Completion confirmed → Ticket closed`

For a visit without medication:

`Consultation signed → No other work pending → Completion confirmed → Ticket closed`

Show **Finish visit** only to the authorised role at the final station or checkout.
The completion panel should summarise the consultation, pharmacy outcome, other tasks,
follow-up instructions and anything that will remain under follow-up after departure.
Recheck closure eligibility on the server when the user confirms.

| Situation | Closure rule |
|---|---|
| Consultation remains a draft | Keep open; direct staff to the responsible clinician |
| Medication still awaiting supply or clarification | Keep open unless an authorised alternative outcome and follow-up plan are recorded |
| Investigation required before discharge | Keep open until reviewed or the clinician explicitly revises the plan |
| Result expected after the patient leaves | May close the attendance with a named result-review owner and tracked follow-up task |
| No medication or other work needed | Authorised clinician/checkout can finish after the signed consultation |
| External prescription or referral | Record the handover/instructions and outcome; do not label external care as completed |
| Patient leaves early or cannot be found | Record the actual departure outcome, unfinished tasks and their disposition; do not mark normal completion |
| Patient temporarily misses a call | Mark the stage call as missed; recall preserves the same encounter |
| Visit spans midnight | Keep its identity and pending work; midnight must not automatically close it |

On successful closure, record actor, time, outcome and any reason. Remove the visit
from active worklists, retain its complete history, and prevent new ordinary orders
or dispensing against a closed visit. Later collection uses the explicit linked open
pharmacy attendance described in Section 13.3. Corrections, outstanding-result review
and an authorised reopening follow explicit audited paths.

**Default recommendation:** use an explicit final confirmation for the first version.
Pharmacy completion can suggest **Finish visit**, but should not silently close it.
Later, configurable automatic closure could be considered once the task model is reliable.

## 8. Status model proposal

Avoid one large status enum that attempts to describe every record at once.

| Record | Proposed states / fields |
|---|---|
| Visit | `OPEN`, `CLOSED`; lifecycle mode `LEGACY` / `MANAGED`, closure outcome and optional reopen history |
| Service task / queue stage | `WAITING`, `CALLED`, `IN_PROGRESS`, `ON_HOLD`, `DONE`, `CANCELLED` |
| Consultation | `DRAFT`, `SIGNED`, with linked amendments |
| Prescription | `DRAFT`, `RELEASED`, `ON_HOLD`, `PARTIALLY_DISPENSED`, `DISPENSED`, `CANCELLED` |
| Visit closure outcome | `COMPLETED_CARE`, `REFERRED`, `TRANSFERRED`, `LEFT_BEFORE_COMPLETION`, `CANCELLED`; each with appropriate detail |

The visible stage comes from active service tasks. If several are pending, show them
all; do not let a single “current stage” field conceal a pharmacy hold or a pending review.

Prefer one patient-facing ticket reference with separate internal stage entries. This
supports recalls and additional tasks without repeatedly issuing a new patient number.
Existing cross-facility transfer creates a linked destination visit/ticket; preserve
that explicit linkage rather than pretending both facilities share the same encounter.

The existing queue `COMPLETED` action needs a deliberate migration decision. Introduce
**Finish this step** for stage work and reserve **Finish visit** for encounter closure.
Do not reinterpret all historical completed tokens as proof that clinical care or
medication supply was completed.

## 9. What the current code already does

Checked against the repository while preparing this brainstorm:

| Capability | Current position |
|---|---|
| Vitals capture/history | Implemented against `visitId`, with corrections and additional observations |
| Triage scoring | Draft decision support; deployment clinical sign-off and automatic paediatric TEWS remain outstanding |
| Queue ticket lifecycle | `ISSUED`, `CALLED`, `MISSED`, `COMPLETED`, `CANCELLED` |
| Visit lifecycle | Visit exists, but currently has no open/closed status |
| Consultation and diagnosis | No dedicated consultation entity in the inspected prescribing flow |
| Prescription creation | Directly linked to visit; items currently contain drug name, dosage and quantity |
| Pharmacy queue | Lists `PENDING` prescriptions for a facility |
| Dispensing | Whole-prescription transition to `DISPENSED`, with actor/time record |
| Final closure coordination | No consultation/pharmacy/visit completion coordinator in the inspected services |

Relevant implementation files: [Visit](../Backend/src/main/java/co/ehealth/platform/visit/Visit.java),
[TokenStatus](../Backend/src/main/java/co/ehealth/platform/visit/TokenStatus.java),
[PrescriptionService](../Backend/src/main/java/co/ehealth/platform/pharmacy/PrescriptionService.java),
and [vitals implementation notes](vitals-implementation.md).

## 10. Ownership, reliability and audit

- Clinical records, prescriptions and dispensing must use their respective server-side
  permissions. Queue-management access alone must not confer clinical sign-off rights.
- Validate patient, visit, facility and record relationships on every transition.
- Record each handover, assignment, signature, hold, amendment, dispensing event and
  closure with actor/time and a reason where appropriate.
- Use idempotency for combined save/handover and dispensing actions, and concurrency
  checks so two staff members cannot complete conflicting actions.
- Closure must check all required tasks and prescriptions atomically. A new order racing
  with closure must either keep the visit open or fail clearly; it must not be stranded.
- After a failed request, retain unsaved form content and show what did or did not save.
- Keep worklists current and show stale/loading/error states. Unfinished work from a
  previous day must remain discoverable even if the default queue filter is “today”.
- Pending results after closure require an owner, due/review state and escalation path;
  a note saying “follow up” is not sufficient task tracking.

## 11. Suggested delivery order

1. **Visit lifecycle and stage handover:** introduce explicit open/closed visits,
   legacy/managed mode, service tasks, reliable vitals-to-consultation routing and
   stage-aware worklists. Keep operational activation off until the release gate below passes.
2. **Consultation MVP:** claim/start, draft notes, diagnosis certainty, sign-off and next-step
   selection. Keep latest vitals visible in the consultation workspace.
3. **Prescription release and pharmacy outcomes:** connect prescriptions to consultations,
   separate drafts from released orders, and handle clarification/cancellation/partial supply.
4. **Completion coordinator:** explicit final review, atomic close checks, non-routine outcomes,
   and audited reopen/correction behaviour. Include the minimal owned result-review tracker
   before allowing closure with pending external reports. Build linked collection attendance
   before offering deferred medicine collection.
5. **Investigations and follow-up:** owned tasks, results review, referrals and reassessment
   reminders and electronic integrations. Until supported, routes requiring these capabilities
   must not claim tracked completion.

**Operational release gate:** Phases 1–4 are an incremental engineering sequence, not
permission to activate an incomplete patient journey. Enable managed visits per facility
only after its complete supported journeys and exception outcomes pass acceptance tests.
See Section 13.13 for legacy behaviour and safe feature deactivation.

## 12. Scenarios to verify before release

| Scenario | Expected result |
|---|---|
| Save initial vitals and route | One reading, one consultation task, visit remains open |
| Save repeat vitals during consultation | New reading; consultation assignment/stage preserved |
| Two clinicians start the same consultation | One claim succeeds; the other sees the current owner |
| Complete consultation without medication | No phantom pharmacy task; completion review available |
| Save a draft prescription | Nothing appears in the dispensing queue |
| Release two prescriptions | Both remain tracked until individually resolved |
| Pharmacy requests clarification | Order is held; visit cannot appear normally complete |
| Dispense some items only | Actual quantities saved; outstanding supply stays visible |
| Double-click dispense or retry after disconnect | One supply event; no duplicate quantity |
| Close while an order is being released | Consistent result with no orphaned pending order |
| Patient leaves before pharmacy | Departure outcome recorded; medication is not marked supplied |
| Patient misses a call and returns | Same visit and records retained on recall |
| Close with a future result pending | Attendance closed; owned review task remains active |
| Closed visit needs correction | Audited amendment/reopen flow; historical records preserved |

## 13. Answers and implementation decisions

The following answers are the recommended product and engineering baseline requested
for this document. Implement against these decisions rather than leaving the questions
unresolved. They do not certify clinical scope of practice or constitute deployment
clinical sign-off. The facility's clinical lead must validate the signing-role matrix
and triage policy; these are the explicit clinical configuration dependencies below.
Updated 9 September 2026. This section takes precedence over earlier tentative wording.

### 13.1 Who may finish a visit?

**Answer: authorised clinicians, or an authorised pharmacist at the final station.**

Introduce facility-scoped `VISIT:CLOSE` permission. Grant it to Doctor, Professional
Nurse, Clinician and Occupational Health Practitioner roles only where the facility's
role matrix authorises their clinical work. A pharmacist may close after completing
pharmacy if a signed clinical disposition already permits departure and no other task
blocks closure. The pharmacist does not sign the consultation on the clinician's behalf.

Receptionists, queue marshals and organisation admins do not receive routine clinical
closure permission by default. Reopening and administrative cancellation use separate
permissions with mandatory reasons. The server checks all closure conditions regardless
of which role clicks the button. Role names are deployment mappings, not proof of scope.

### 13.2 Is a separate checkout desk required?

**Answer: no. The final service station confirms completion in v1.**

After consultation without medication, the clinician selects **Finish visit**. After
pharmacy, authorised pharmacy staff see that action if decision 13.1's checks pass.
If the current worker lacks permission, show **Awaiting completion confirmation** in
the authorised team's worklist with a named owner. Do not leave the visit stranded.
A separate checkout station can be configured later without changing the lifecycle.

### 13.3 Can medicine be collected later?

**Answer: yes, through a linked pharmacy-only attendance, once that path is enabled.**

Before the original attendance closes, create a follow-up collection task with the
original prescription ID, outstanding items/quantities, destination, due date and
responsible pharmacy team. Record the agreed arrangement and clinical disposition.
The original prescription remains pending or partially dispensed; it is not cloned,
marked fully supplied, or authorised again merely because the patient returns.

The returning patient gets a new pharmacy-only visit/ticket linked to that task and the
original visit. It does not require another consultation or vitals by default; staff
can route a new clinical concern to care. Dispensing verifies the original order is
still actionable and enforces cumulative quantity limits across all attendances.

This is a narrow exception to the closed-visit order rule in Section 7: later dispensing
occurs through the linked open collection attendance, against the existing authorised
order. Ordinary new orders against the closed encounter remain blocked. Until the
collection path is built, disable **Arrange later collection**; unresolved supply keeps
the attendance open unless a clinician records another appropriate departure outcome.

### 13.4 Which investigations ship first, and who owns results?

**Answer: v1 supports the existing point-of-care results and manual external reports.**

The first-release result types are blood glucose, haemoglobin, the supported urine
dipstick components and urine pregnancy test. Add attachment of external laboratory
and imaging reports to the relevant visit, with report date, source and review state.
Uploading a report does not mark it reviewed or replace structured values already saved.
Electronic laboratory/radiology ordering, device interfaces and automatic result import
are deferred. Do not display a working electronic order action before it exists.

The requesting/signing clinician owns review, with a named covering clinician or team
for absence. Any result expected after departure needs a `ResultReviewTask` recording
owner, expected/due date, pending/received/reviewed state, acknowledgement and subsequent
action or patient contact. Overdue tasks appear in that team's worklist. This minimal
manual follow-up tracker is required before enabling closure with a pending result;
it cannot wait for the later electronic-investigation phase.

### 13.5 Which diagnosis terminology is required?

**Answer: use free text plus certainty for the initial clinical workflow; prepare for coding.**

Store diagnosis text, provisional/confirmed certainty, primary/secondary designation,
author and signing time. Allow a symptom-based assessment. Include nullable coding
system, catalogue version, code and display text fields so coding can be introduced
without replacing historical diagnoses.

Do not auto-invent codes or claim billing/claims readiness. When a deployment requires
coded diagnoses, load its approved, versioned catalogue and validate selections before
enabling the relevant claims/export feature. No specific catalogue has been supplied
for this deployment, so a mandatory catalogue is not assumed for the v1 clinical screen.

### 13.6 How are existing visits and completed tickets reconciled?

**Answer: preserve them as explicitly legacy records; do not infer clinical completion.**

Add `lifecycleMode = LEGACY | MANAGED`. Existing visits and visits created while the
feature is off are `LEGACY`; new visits after facility activation are `MANAGED` and `OPEN`.
For legacy visits, show **Legacy encounter — clinical closure not recorded** rather than
presenting a backfilled `OPEN` status as an outstanding managed care obligation.

Keep historical ticket states, prescriptions and dispensing records unchanged. Existing
pending pharmacy orders remain visible until resolved; legacy mode must not hide them.
Managed worklists filter by mode and active tasks, rather than every visit with `OPEN`.
An active legacy visit may be adopted through an audited reconciliation action that
identifies existing records and creates only the outstanding tasks. Completed historical
attendance stays searchable without bulk-generating consultation tasks or closure dates.

### 13.7 Is diagnosis authorisation role-based or licence-based?

**Answer: use both for signing; use a separate role/permission gate for drafting.**

`CONSULTATION:DRAFT` permits approved clinical staff to record unsigned notes.
`CONSULTATION:SIGN` additionally requires current registration with the appropriate
council and an explicit facility-approved scope for the encounter/service. Check that
eligibility server-side at signing, including when a licence expires after draft creation.
An ineligible author can retain the draft and hand it to an eligible signer, whose
identity and responsibility are recorded separately.

Do not reuse `canPrescribe()` as `canDiagnose()`: the existing implementation treats
either a current HPCSA or SANC record as prescribing eligibility, which is not a
complete diagnosis/signing authorisation matrix. Implement a dedicated eligibility
check, with Doctor as the initial candidate signing role; enable nursing/other clinical
roles only through the validated service-scope matrix. Council membership alone does
not populate that matrix. Historical signatures retain the eligibility snapshot from
signing and are not erased when registration later expires.

### 13.8 Is a service task a new entity?

**Answer: yes. Introduce `VisitServiceTask`; do not repurpose `QueueToken`.**

Each stage occurrence has its own ID, visit ID, ticket reference, stage type, destination,
status, assignee, timestamps, priority metadata and concurrency version. A return to
consultation is a new linked occurrence. Repeating measurements within the same active
consultation does not itself create another workflow task.

`QueueToken` retains patient-facing ticket identity and legacy compatibility. Managed
stage Call/Start/Finish changes the task, not the overall ticket to `COMPLETED`. Final
closure coordinates the visit, overall ticket and required tasks in one transaction.
Use a dedicated managed-ticket completion transition; the old CALLED-only queue
Complete method must not be applied unchanged to stage completion.

### 13.9 Are transfer and referral separate outcomes?

**Answer: yes. Use `TRANSFERRED` and `REFERRED` separately.**

`TRANSFERRED` records completed responsibility handover and a linked receiving encounter
when the destination is in the platform. Store destination, accepting person/service,
handover time and disposition of outstanding tasks/orders. For an external transfer,
record equivalent handover evidence without inventing an internal destination visit.
Creating a destination ticket alone does not close the source visit as transferred.

`REFERRED` records an onward-care plan, referral document and destination; it does not
assert acceptance or treatment by the receiving service. A referral can coexist with
ongoing on-site work; apply its closure outcome only when the current attendance is
ready to end. Neither outcome means medicines were dispensed.

### 13.10 Should vitals capture claim or lock the patient?

**Answer: claim the initial vitals task, not the patient record.**

Selecting **Start vitals** performs an atomic assignment. Other staff see the owner
and cannot silently finish that same task. Provide **Release task** and an authorised,
audited **Take over** action. A browser closing does not mark the task done; stale
claims remain visible for release/takeover rather than permanently locking care.

Repeat and emergency observations remain append-only and available to authorised
clinical staff even when another task is claimed. Those saves do not steal task ownership
or complete another person's handover. Use optimistic concurrency for task transitions
and idempotency for observation saves; distinct genuine readings must remain distinct.

### 13.11 Should RED automatically boost priority?

**Answer: a clinician-confirmed final RED gets immediate priority automatically;
staff should not have to press Boost as a second step.**

Store clinical urgency separately from operational Boost. Within the applicable service
worklist, sort confirmed clinical urgency first, operational adjustments within that
urgency band second, and stage waiting time last. An operational boost cannot put a
routine patient ahead of a confirmed emergency. Unknown/unassessed priority remains
explicit and visible for initial assessment; it is not silently treated as Green.

RED also creates an immediate handover alert for staff acknowledgement, not just a
different row colour. It does not autonomously claim that a clinician has accepted care.
Keep this integration behind the facility's triage-policy activation setting. The current
draft calculated colour alone must not trigger autonomous routing. At activation, use
explicit clinical confirmation until an approved automated policy is configured.
Lowering confirmed urgency requires an authorised clinical override with a reason;
repeat measurements and overrides update the ordering and audit history together.

### 13.12 What happens to Cancel, Transfer, Boost and Reactivate?

**Answer: retain the actions, but give each an explicit stage or encounter scope.**

Use the mapping below. Existing legacy actions keep their current semantics; new
managed actions use task permissions and transition rules. A row action must never
silently cancel a prescription, close a whole visit or reopen a signed record.

### 13.13 What is the interim behaviour between phases?

**Answer: ship schema additively, but keep the new operational lifecycle off until
a complete supported journey can close.**

Phase 1 can add lifecycle columns and tasks with a per-facility feature flag off.
During this period, visits remain `LEGACY`; existing queue Complete keeps its queue-only
meaning. Do not manufacture signed consultations, auto-close old visits, or move patients
into managed worklists that cannot complete. Phase 2 consultation alone does not enable
the full workflow: prescription outcomes and minimum final closure coordination are
also required, currently covered by Phases 3 and 4.

Activate `MANAGED` for new visits only when a facility passes both the no-medication
journey and, if pharmacy is offered, the medication journey, including exception outcomes.
Keep unsupported routes disabled. If the feature is disabled after activation, stop
creating new managed visits but keep the managed workflow available to finish existing
ones. Never downgrade in-flight managed visits to legacy mode to evade closure checks.

### Row-action mapping (decision 13.12)

| Existing action | Proposed scope and behaviour |
|---|---|
| Cancel | Cancel an eligible waiting/called stage with a reason. An in-progress task requires an explicit interruption/handover outcome. Cancelling the whole attendance is a separate permissioned action that resolves every outstanding task/order and records a visit outcome. Queue staff cannot cancel a clinical prescription. |
| Transfer | Preserve current cross-facility linked-visit behaviour. Explicitly hand over or resolve source tasks/orders; do not copy a prescription as a newly authorised duplicate. Within-facility routing changes the destination task and keeps the visit. |
| Boost | Adjust operational priority on a waiting stage with actor/reason. Preserve clinical urgency as a separate ordering constraint once enabled. |
| Reactivate / Recall | Record a missed call as an event and return its task to waiting without clearing its original waiting time. Cancelled-task reactivation requires an open visit, a reason and checks that no replacement task exists. A finished stage needing new work gets a new occurrence. A closed visit requires explicit authorised reopening, not implicit revival through a row action. |

Before rollout, test competing vitals claims, licence changes during drafting/signing,
repeated stage occurrences, referral versus transfer outcomes, clinical/manual priority
ordering, every row action with pending prescriptions, and completion during mixed-version
deployment. These supplement the patient scenarios in Section 12.
