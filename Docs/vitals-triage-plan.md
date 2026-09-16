# Vitals / Triage Capture — Brainstorm

Status: **brainstorm / planning only — nothing in this document is built yet.**

Scope: the missing link in the patient journey (queue → **vitals/triage** → doctor →
prescription → pharmacy). Prescriptions and pharmacy already exist in this codebase;
queue management is built and tested (see `queue-appointments-plan.md` and
`queue-system-improvements.md`). This is the one clinical step with nothing built for
it at all yet — RECQ-US-008/009/010 in the original backlog.

---

## 1. What goes on the page

A single capture form, one screen, filled in at the moment a nurse (or doctor/clinician)
has the patient in front of them:

| Field | Type | Notes |
|---|---|---|
| Respiratory rate | number (breaths/min) | |
| Heart rate / pulse | number (bpm) | |
| Blood pressure | two numbers (systolic / diastolic, mmHg) | TEWS scores off systolic only, but both are standard to record |
| Temperature | number (°C) | Metric, matching the rest of this platform |
| SpO2 | number (%) | Standard vital; not part of classic TEWS scoring but always captured alongside it in practice |
| Oxygen support | Room air / supplemental oxygen | Required context for interpreting SpO2; when supplemental oxygen is selected, capture delivery device and flow rate |
| AVPU | select: Alert / Voice / Pain / Unresponsive | Consciousness level — categorical, not numeric |
| Mobility | select: Walking / Mobile with assistance / Immobile | Part of the TEWS score |
| Pain score | number plus scale | Store the scale used as well as its value; pain can also act as a clinical discriminator |
| Patient group | Adult / younger child / older child | Selected automatically from demographics/height where possible and visibly confirmed before scoring |
| Emergency signs | structured checklist | Checked before routine vitals; any emergency sign permits immediate Red classification without waiting for the form to be completed |
| Clinical discriminators | structured multi-select plus notes | Very urgent/urgent clinical signs that can raise priority independently of TEWS |
| Presenting complaint | short free text | "Why is the patient here today" — not itself a vital sign, but the standard companion field captured at the same time; gives the doctor context before they even open the chart |

**Deliberately deferred, not in v1:**
- Full urine dipstick detail (RECQ-US-009) — a separate clinical step, not part of
  TEWS scoring itself. The data model must nevertheless support additional
  investigations such as urine results, glucose, and haemoglobin because they can
  influence final SATS priority.
- Adult height/weight and BMI. **Paediatric weight/height are not deferred** because
  they can affect selection of the paediatric scoring profile and safe medication
  dosing.

**Computed, not entered:**
- **TEWS score** (sum of points across the applicable physiological observations),
  calculated server-side using the approved adult or paediatric scoring profile.
- **Calculated SATS colour**, derived from emergency signs, clinical discriminators,
  TEWS, and applicable additional investigations — not from TEWS alone.
- **Final triage colour**, which normally equals the calculated colour but may be
  changed by an authorised senior clinician with a mandatory reason and audit event.

### 1.1 SATS workflow, not TEWS alone

```text
Emergency signs?
├── Yes → RED immediately → start emergency care; do not delay for data entry
└── No
    → assess very urgent / urgent clinical discriminators
    → capture observations and calculate age-appropriate TEWS
    → check applicable additional investigations
    → calculate SATS colour and target time
    → authorised senior-clinician override, if clinically necessary
```

The interface must never imply that a numeric TEWS is the whole triage decision.
It must provide a fast **Emergency — assign Red now** action that saves the minimum
available clinical context while care proceeds.

### 1.2 Adult and paediatric profiles

Adult thresholds must never be silently applied to a child. Store the scoring profile
used (`ADULT`, `PAEDIATRIC_YOUNGER`, or `PAEDIATRIC_OLDER`) and the patient's age and
height used to select it. If the required demographic/height information is missing,
the system must stop automatic scoring and ask the clinician to choose and confirm the
appropriate profile. Exact boundaries and tables remain blocked on clinical sign-off.

**Validation:** range-check each field (e.g. HR outside roughly 20-300 is almost
certainly a data-entry slip), but as a **confirm-anyway prompt, not a hard block** — a
genuinely critical patient can have vitals outside "normal" ranges, and a form that
refuses to save an accurate but extreme reading is actively dangerous in exactly the
cases it matters most.

Distinguish **abnormal but plausible**, **technically implausible**, **not measured**,
and **unobtainable**. A missing/unobtainable observation must never default to zero or
normal. When staff confirm an unusual value, store the affected field, validation rule,
confirming user/time, and optional note. Units and decimal precision are fixed by the
API rather than accepted as arbitrary strings.

**Explicitly not in v1:** routine in-place editing of a saved reading, printing/exporting
vitals, and a dedicated mobile application. Incorrect clinical data still requires the
first-release correction workflow in §4.1; immutability cannot mean that a known bad
reading remains presented as current.

---

## 2. Who enters it, and from where

**Who:** queue management permission alone is too broad for clinical observations; a
queue marshall or receptionist must not gain clinical-write access merely because they
can manage tokens. Add `TRIAGE:VIEW`, `TRIAGE:CAPTURE`, and `TRIAGE:OVERRIDE` (or
equivalent finer-grained permission actions). Professional Nurse, Doctor, Clinician,
and Occupational Health Practitioner may receive capture permission according to the
tenant's role matrix. Override is narrower and limited to the approved senior-clinician
roles. Enforce all three server-side and facility-scope them.

**From where:** `PatientDetailPage`, as a new section alongside the existing
**Start a visit** and **Prescribe** cards — not a brand-new standalone route, and not
crammed into the Queue table itself (too many fields for an inline table row, and this
app has no modal/dialog component yet to pop one open from there instead). The natural
sequence on that page becomes:

```
Start a visit  ->  Capture vitals  ->  Prescribe
```

**Getting there from the queue:** the Queue page's row action needs a one-click
"Vitals" button on a **CALLED** token (that's the moment the patient is actually at the
counter) that jumps straight to that patient's page. This needs one small supporting
change: `patientId` isn't currently exposed on a queue entry (only name and MPI are) —
add it to `QueueEntryResponse` so that link can exist without the nurse having to
search for the patient by name mid-workflow.

**Open question:** should a doctor's "Prescribe" action be soft-nudged ("no vitals
captured yet for this visit") or hard-blocked until vitals exist for the current visit?
Leaning toward a visible nudge, not a hard block — there will always be a legitimate
edge case (a doctor who's also done the triage themselves, a walk-in the vitals step
gets skipped for) where blocking outright causes more friction than it prevents error.

---

## 3. Linking the data to the patient

New `TriageAssessment` entity, linked by **`visitId`**, not `tokenId` — vitals are a
clinical fact about the visit, not a queue-mechanics concern, and a token can be
missed/reactivated/reissued while the underlying visit (and its vitals) stay the same.
`Visit.patientId` is what ultimately ties it back to the patient — same indirection
`QueueToken` already uses (`token -> visit -> patient`), so nothing new architecturally,
just a new entity following the existing shape.

**Normalized from the start, applying the lesson from the queue-token work:** each
capture is its own row, written once and never edited in place. If a nurse re-checks
vitals later in the same visit (patient's been waiting two hours, temperature's worth
re-taking), that's a **new** `TriageAssessment` row, not an update to the old one —
"current" is the latest valid row by `observedAt` for that visit. This avoids
the exact problem `queue_tokens`' wide nullable columns had: overwriting a field
silently destroys the record that the earlier reading ever happened. A vitals reading
is an observation, not a mutable state, so it should never have been editable-in-place
to begin with.

---

## 4. Recording who took it

Every `TriageAssessment` row carries `capturedByUserId` (who), derived server-side
from the authenticated session — never a field the form itself submits, so it cannot
be misattributed. Display it alongside the observation and recording times wherever
a reading is shown: *"Captured by Zanele Khumalo (Professional Nurse)
— 14:32."*

Use two timestamps with distinct meanings:

- `observedAt`: when the measurements were actually taken.
- `recordedAt`: server time when the assessment was saved.

For ordinary online capture these are effectively the same. Delayed/offline entry may
set an earlier `observedAt`, but requires explicit indication and audit. The authenticated
user remains server-derived and cannot be supplied by the client.

### 4.1 Correction without destroying history

Clinical observations are append-only, but a known erroneous entry must be correctable.
Never delete or overwrite it. Mark the original `ENTERED_IN_ERROR` or `SUPERSEDED` and
create a replacement assessment linked through `supersedesAssessmentId`. Store the
correction reason, actor, and time. Latest/current queries return the latest **valid**
assessment, while the timeline continues to show the original and its correction.

### 4.2 Reproducible scoring snapshot

Each assessment stores the raw observations plus the per-component points, total TEWS,
scoring profile, algorithm/table version, discriminator-derived minimum priority,
calculated colour, final colour, target time, and any override metadata. Historical
scores must remain reproducible after the configured clinical tables change.

---

## 5. Where it's viewable

- **On the patient's page**, as a chronological list/timeline of every assessment for
  this visit (and arguably every past visit too, for a returning patient — worth
  deciding whether the view scopes to "this visit" or "this patient's full history";
  leaning toward showing this visit's readings prominently with older visits
  collapsed/linked rather than one long undifferentiated list).
- **On the queue list**, as a small colour badge (Green/Yellow/Orange/Red) next to a
  token once it has at least one assessment — gives every nurse glancing at the queue
  an at-a-glance read on who's actually most urgent, not just who boosted their own
  priority manually. This already refreshes for free on the queue's existing 5-second
  poll once the badge exists.
- **In consultation and prescribing**, show the latest valid assessment without
  re-keying, its observation time, final colour, and a clear link to the full trend.
  This satisfies CSAC-US-002 and keeps clinical decisions tied to the same visit data.
- **Not** a separate reporting/analytics view in v1 — that's the eventual home for
  "average TEWS score by hour" type dashboards, out of scope until the capture and
  display pieces are proven out.

### 5.1 Reassessment and deterioration

Repeat observations need operational meaning, not merely a chronological list:

- Calculate `reassessmentDueAt` from final colour and facility-approved policy.
- Show due-soon and overdue warnings without silently creating a new assessment.
- Highlight material deterioration and immediately recalculate clinical priority.
- Identify exactly which latest valid assessment currently drives queue ordering.
- Never reduce urgency automatically because of a later lower score; require an
  authorised clinician to confirm a downgrade and record why.

### 5.2 Queue integration

Triage cannot ship as a colour badge while queue ordering ignores that colour. Once a
final Red or Orange priority is saved, update the active token's clinical priority in
the same transaction (or through a reliably processed event), recompute its position
server-side, and audit that triage caused the promotion. Emergency Red handling must
also create a visible/ audible staff alert; moving a row alone is not sufficient.

Manual Boost remains a separate, reasoned override. The token should expose both the
clinical priority and any manual override so staff can see why it is ahead. Appointment
time or manual queue order must never outrank greater clinical urgency.

### 5.3 Endpoint safety and idempotency

Before capture, the backend verifies that the visit exists, belongs to the expected
patient and facility, is still active, and that the patient is not archived or marked
deceased. It also verifies the acting user's clinical permission at that facility.
Capture requests carry an idempotency key so a retry or double-click cannot create two
identical assessments. Patient identifiers must not appear in ordinary application
logs or validation telemetry.

---

## 6. Still open — needs a decision before this goes further

- Exact TEWS scoring bands (which RR/HR/BP/Temp ranges map to how many points, and
  which point totals map to which colour) need a clinician or compliance reference to
  confirm against the licensed, approved SATS materials. This includes adult and both
  paediatric profiles, discriminator rules, additional-investigation rules, target
  times, and downgrade restrictions. Getting a cutoff wrong is a patient-safety issue,
  not a code-quality issue.
- Which clinical roles may capture, override upward, and override downward?
- Which additional investigations are mandatory for each presenting complaint or
  discriminator in the first release?
- What reassessment interval applies to each colour in this facility type?
- Should "Prescribe" require vitals to exist for the current visit, or just nudge?
- Does the vitals view on the patient's page scope to this visit only, or their full
  history across visits?

---

## 7. Suggested build order

0. Clinical governance: obtain approval for the exact SATS version, adult/paediatric
   tables, discriminators, additional investigations, target times, override roles,
   downgrade policy, and reassessment intervals. Record the source/licence and test
   fixtures. No production scoring ships before sign-off.
1. Backend foundation: permissions; `TriageAssessment` plus scoring/version and
   correction metadata; migration; visit/patient/facility guards; idempotent capture;
   latest-valid and history endpoints.
2. Scoring engine: emergency-sign fast path, clinical discriminators, approved adult
   and paediatric TEWS calculators, additional-investigation adjustments, final-colour
   calculation, and exhaustive boundary tests from the approved fixtures.
3. Frontend capture: emergency fast path, patient-profile confirmation, observation
   form, unusual-value confirmation, immediate score breakdown/colour feedback, and
   entered-in-error/correction workflow.
4. Navigation and clinical reuse: expose `patientId` on `QueueEntryResponse`, add the
   CALLED-row **Vitals** action, and show the latest valid assessment in consultation
   and prescribing without re-keying.
5. Queue safety integration: triage badge, transactional Red/Orange promotion,
   emergency alert, explicit ordering reason, and concurrent call-next tests.
6. Reassessment: due/overdue timers, deterioration alerts, trend view, and controlled
   downgrade confirmation.
7. Later: full urine-dipstick capture, device integration, printing/export, analytics,
   and broader mobile/offline optimisation.

---

## 8. Minimum acceptance criteria

- An emergency sign can assign Red immediately without waiting for complete vitals.
- Adult scoring is never used for a paediatric patient without explicit authorised
  confirmation, and missing required data never scores as normal.
- Every result shows raw values, component points, scoring version, calculated colour,
  final colour, target time, actor, and observation/recording times.
- Implausible values require confirmation and retain the confirmation evidence.
- Override requires an authorised role, structured reason, optional note, and audit.
- Correction preserves the original and removes it from latest-valid calculations.
- A retry with the same idempotency key creates exactly one assessment.
- Red/Orange final priority updates the active facility queue safely and immediately.
- Consultation and prescribing reuse the latest valid visit assessment without
  requiring staff to enter the measurements again.
- The complete adult and paediatric boundary-test suite passes against clinically
  approved examples before deployment.

---

## 9. Clinical references and governance

Implementation must use the exact SATS materials approved by the organisation's
clinical governance owner, not ranges copied from this brainstorm. Starting references:

- [Emergency Medicine Society of South Africa — SATS overview and resources](https://emssa.org.za/special-interest-groups/the-south-african-triage-scale-sats/)
- [SATS training manual](https://emssa.org.za/wp-content/uploads/2017/10/SATS-Manual.pdf)
- [South African National Department of Health — paediatric hospital care](https://www.health.gov.za/wp-content/uploads/2023/04/POCKET-BOOK-OF-HOSPITAL-CARE-FOR-CHILDREN-2016.pdf)

Record the approved document title/version/date, local adaptations, approving clinician,
approval date, and software algorithm version. SATS materials carry licensing terms;
confirm that the intended commercial/deployment use and any adapted charts comply
before reproducing them in the product.
