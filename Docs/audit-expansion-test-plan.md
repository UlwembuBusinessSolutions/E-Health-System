# eHealth audit expansion test plan

Date: 2026-09-16  
Status: Planned tests; not implemented or executed by this documentation task.  
Requirements: [Audit expansion and view plan](audit-expansion-plan.md)

## 1. Purpose and release scope

Validate the audit views, event accuracy, authorization, storage integrity and clinical traceability described in the expansion plan. Test each delivery phase against its stated gate. Existing workflows must remain functional throughout rollout.

A mock-driven browser test proves presentation behavior only. It does not prove database durability, actual API authorization, retention protection, or event completeness. Those require real backend and PostgreSQL integration tests.

## 2. Environment and fixtures

Use an isolated development/test deployment and synthetic people and records only. Disable external email and alert delivery; use a test mailbox/sink. Do not run permission-denial, failure-injection, migration or load tests against the user's working database.

Prepare:

- Two organizations A/B with separate tenant schemas. Organization A has clinics A1/A2 and a pharmacy; B has clinic B1.
- A platform operator, organization administrator, designated auditor, clinician limited to A1, pharmacist, read-only staff member, disabled user and anonymous session. Create explicit audit/export permissions independently of job titles.
- Two synthetic patients in different organizations and one patient outside the clinician's facility scope.
- A visit, vitals/triage assessment, signed and amended consultation, and a prescription containing three independently actionable items. Include legacy records without new audit fields.
- Existing platform action codes, new catalog codes, an unknown historical code, deleted/renamed actor references, null request metadata, long safe text and attempted HTML/script/formula input.
- At least 250 events for paging; multiple events at the same timestamp. Create date-boundary events immediately before, at and after SAST midnight, and exactly at the exclusive upper boundary.
- A separate performance dataset: proposed baseline of 100,000 platform events and 1,000,000 tenant events distributed across organizations. Record actual hardware, indexes and distribution with results.
- A controllable backend clock; separate migration and runtime database accounts; an injection point for business rollback, audit write failure, outbox retry and export failure.

Capture screenshots/PDFs only with synthetic data. Record application revision, browser, migrations, timezone and fixture seed in every execution report.

## 3. Functional and view test cases

| ID | Priority / layer | Steps | Expected result |
| --- | --- | --- | --- |
| AT-01 | P0 / inventory | Enumerate all producer call sites and existing frontend/API readers; reconcile each with the action catalog and access matrix | Every current event is classified as covered, enriched, intentionally excluded with reason, or missing; existing events are not duplicated |
| AT-02 | P0 / API + browser | Simulate initial 500/network failure; retry successfully; then fail a background refresh after results exist | Explicit error/retry on initial failure; never 'no activity'; previous results remain marked stale after refresh failure |
| AT-03 | P1 / API + browser | Select clinic creation, mail settings update, operator reset/enable/disable; filter an action with zero events; load an unknown historical action | Complete stable catalog; correct filtering; quiet actions remain selectable; unknown codes render safely |
| AT-04 | P0 / PostgreSQL + browser | Filter 16 Sep 2026 in Africa/Johannesburg with browser set to another timezone; seed 15 Sep 22:00Z and 16 Sep 22:00Z plus neighboring instants | First boundary included, second excluded; selected day means SAST consistently; detail shows seconds and exact UTC |
| AT-05 | P1 / API | Submit reversed dates, malformed cursor, invalid timezone/limit, overly long search and unsupported filter | Documented 4xx validation responses; no unlimited query or unhandled server error |
| AT-06 | P0 / PostgreSQL + browser | Traverse 250 events including equal timestamps; insert new events during traversal; navigate previous; refresh snapshot | Stable order by time/ID; no duplicate or missing events within the snapshot; new events appear after refresh |
| AT-07 | P1 / API + browser | Combine actor, organization, category, outcome and reference filters; clear one; clear all | Server returns only intersection; counts/cursors match scope; no client-only filtering of an incomplete page |
| AT-08 | P1 / browser | Change filters, navigate pages, use back/forward and reload; inspect URL | Non-sensitive state restores; filter changes reset paging; no patient names/clinical search content in URL |
| AT-09 | P1 / browser | Open row details using mouse and keyboard; copy ID; open permitted related record; load missing metadata and long values | Readable summary and field differences; copy works; safe null labels; unauthorized record link absent and direct API access denied |
| AT-10 | P1 / browser + manual | Use 390px mobile and desktop; keyboard-only navigation, Escape, 200% zoom, light/dark modes and screen reader spot-check | No clipped controls; mobile cards/detail panel usable; focus trapped appropriately and returned; labels/outcomes understandable without color |
| AT-11 | P0 / integration | Create, disable and reset another operator; rename actor later; inspect event and legacy records | Actor differs from target; IDs remain traceable; captured historical identity retained; legacy unknown values not invented |
| AT-12 | P0 / integration | Attempt successful/failed/locked login with known and unknown identities; fail the surrounding business operation | Correct success/failed/denied events; unknown actor supported; failure event survives rollback; no password/token payload |
| AT-13 | P1 / integration | Repeat identical request/delivery retry with its idempotency identity; send a genuinely new action | One event per logical successful transition; retries do not duplicate; distinct actions remain distinct |

## 4. Security and integrity cases

| ID | Priority / layer | Steps | Expected result |
| --- | --- | --- | --- |
| AT-14 | P0 / security integration | As A user query B list/detail IDs, change organization/facility params, reuse B cursor, and request B export; repeat as anonymous/disabled user | No B rows, payloads, counts, names or downloadable files leak; documented 401/403 or non-disclosing 404; authorization enforced server-side |
| AT-15 | P0 / security integration | Request clinical audit as platform-only operator, organization admin without clinical permission, and A1 clinician targeting A2; test existing organization audit endpoint as well | Redaction/scope policy applied consistently to old and new endpoints, drawers, counts, related links and export; raw clinical JSON cannot bypass it |
| AT-16 | P0 / integration | Change mail credentials/reset password and submit sensitive fields and malicious text; inspect stored events, response JSON and browser | Secrets/tokens excluded at write time; restricted clinical values removed server-side; HTML shown as text; bounded metadata cannot break writes |
| AT-17 | P0 / HTTP integration | Supply forged X-Forwarded-For directly, then valid traffic through trusted proxy; use IPv6, malformed and overlong metadata; run a background action | Direct spoofing ignored; trusted chain resolved by configured policy; no overflow; system actor/null request data represented honestly |
| AT-18 | P0 / PostgreSQL | Update/delete audit rows with runtime credentials; append valid row; try same operations with migration identity under controlled setup | Runtime append/read permissions match design; UPDATE/DELETE denied; approved maintenance path separate and documented |
| AT-19 | P0 / failure injection | Force audit insert failure during a state change; force business rollback after append; simulate durable queue outage/retry | No successful business mutation without its required durable event; no false success after rollback; failures observable; retries recover without duplication |

## 5. eHealth workflow cases

| ID | Priority / layer | Steps | Expected result |
| --- | --- | --- | --- |
| AT-20 | P0 / integration + browser | Register synthetic patient, update an approved demographic field, archive; retrieve protected record as permitted user and as denied user | Actor/patient IDs and changes accurate; no unnecessary chart copy; access event describes authorized retrieval; denied request never marked successful |
| AT-21 | P0 / integration + browser | Create visit, capture assessment, override triage color with reason, mark assessment entered in error; exercise any implemented correction path | Visit/assessment links retained; original evidence preserved; reason and actor visible to authorized users; no silent overwrite |
| AT-22 | P0 / integration + browser | Create draft, sign consultation, amend signed record with reason, then mark entered in error through supported workflow | Correct event sequence/version links; original signed record traceable; no fictitious amendments; authorized history displays reasons |
| AT-23 | P0 / end-to-end | From signed consultation create three-item prescription; dispense item 1, mark item 2 out of stock, leave item 3 pending; later dispense remaining items | Item IDs, actors and times accurate; intermediate PARTIALLY_DISPENSED rollup explained separately; out-of-stock is not collection; later dispensing preserved; final state matches domain rules |
| AT-24 | P0 / integration + browser | Transfer queue token A1 -> A2, then perform supported patient migration A -> B; inject failure between migration steps | Source/destination events correlate; each viewer sees only authorized side; failure/partial outcome accurately represented; no false completed migration |
| AT-25 | P1 / browser + integration | Open audit with zero records and with no filter matches; refresh repeatedly; inspect counts if enabled | Correct distinct empty states; no false errors; counts use complete authorized query; refresh does not reset filters unexpectedly |
| AT-26 | P0 / PostgreSQL migration | Upgrade populated old schemas and provision a new tenant; read historical rows; disable new UI after writes | Migration succeeds on both paths; no historical loss; legacy detail readable; feature rollback preserves newly written events |
| AT-27 | P0 / integration + browser | Open record/print preview, request print then cancel; send prescriber message with external delivery failure; open audit details repeatedly | Print is labelled requested/generated, never confirmed physical print; message request distinguished from delivery; audit-access logging does not recursively log itself |

### Required demonstration: consultation to pharmacy

Use AT-21, AT-22 and AT-23 as one continuous scenario. Save the visit, consultation, prescription and item IDs in the test report. Verify the timeline against persisted events and the clinical entities, not only the screen. Repeat the restricted-read assertions as another facility user. Capture a desktop drawer and mobile timeline screenshot with synthetic data.

## 6. Export and operational cases

| ID | Priority / layer | Steps | Expected result |
| --- | --- | --- | --- |
| AT-28 | P0 / API + browser | Export a filter spanning several pages; compare IDs/counts with authorized snapshot; include values beginning with =, +, -, @ and control characters | Entire selected snapshot exported within limits; same redaction as view; safe spreadsheet cells; correct quoting/Unicode; export event includes requester/scope/count |
| AT-29 | P0 / integration | Revoke permission after export request, attempt another user's download, wait past expiry, force job failure and retry | Download authorization rechecked; unauthorized/expired file inaccessible; failed job not marked completed; retry does not disclose another user's result |
| AT-30 | P1 / performance | Run first-page, actor/date, organization/date, cursor and large-export queries at representative concurrency; inspect query plans | Bounded rows and memory; proposed initial budget: list API p95 <= 1s with 20 concurrent readers on documented environment; no cross-tenant scans; record measurements and tune before release |
| AT-31 | P0 / operations | In isolated environment archive events according to approved schedule, retrieve archived sample, restore backup, simulate audit storage outage | Retention exceptions respected; archived history recoverable under authorization; backup restoration verified; chosen outage behavior exercised and documented |
| AT-32 | P1 / operations | Trigger repeated test login failures, operator privilege events and audit-write outage; repeat within suppression interval; acknowledge test alert | Correct threshold, recipients, deduplication and acknowledgement; no real external notifications; monitoring failure itself visible |

Performance budgets are proposed acceptance targets, not measured claims. Finalize them with expected tenant sizes and deployment hardware before the performance phase.

## 7. Automation approach

- Backend unit/service tests: category/label mapping, date conversion, change allowlists, actor/target distinction and domain outcome mapping.
- Spring security/API tests: scope checks on every list/detail/export route, including current platform-to-tenant readers; malformed requests and anonymous access.
- Real PostgreSQL integration tests: tenant isolation, time boundaries, stable paging, Flyway upgrade, runtime privileges, rollback and durable retries. An in-memory database is insufficient for these guarantees.
- Browser tests: follow the repository's `Frontend/tests/*.smoke.mjs` convention. Use synthetic API fixtures for UI errors, responsiveness and keyboard interactions; use the real test backend for the required clinical demonstration.
- Manual review: screen-reader spot-check, safe clinical difference presentation, migration/outage runbook and archive recovery evidence.

Suggested future test files: `PlatformAuditQueryTest`, `AuditAuthorizationTest`, `AuditPersistenceIntegrationTest`, `ClinicalAuditWorkflowTest`, and `Frontend/tests/audit.smoke.mjs`. These files are not created by this plan.

Existing build checks, when implementation begins:

```powershell
# From Frontend
npm run build
npm run lint

# From Backend, using an installed Maven (no Windows wrapper was found)
mvn test
```

Run future browser/integration commands according to the test setup implemented in that phase. Do not report planned tests as passed or treat frontend build success as evidence of audit integrity.

## 8. Execution order and exit criteria

1. Establish AT-01 inventory and baseline authorization fixtures.
2. Run Phase 1 API/browser correctness cases before exposing new filters and pagination.
3. Run Phase 2 real-database/security cases before extending sensitive payloads.
4. Run the end-to-end clinical demonstration before enabling patient-level audit views.
5. Enable exports/monitoring only after their respective operational cases pass.

For each phase: all applicable P0 cases must pass; P1 failures require explicit documented disposition and must not hide a scope or data-integrity failure. No unresolved cross-tenant access, secret disclosure, false success event, silent audit loss or destructive migration is acceptable.

Release evidence must include test IDs and results, relevant CI output, synthetic screenshots, migration version, authorization matrix, measured performance where applicable, and any untested limitation. No legal/compliance certification is inferred from passing these tests.

## 9. Test execution report template

| Field | Record |
| --- | --- |
| Build/revision and date | Pending |
| Environment/database/migration versions | Pending |
| Browser/timezone/fixture seed | Pending |
| Phase and executed test IDs | Pending |
| Pass/fail/blocked and defect links | Pending |
| Authorization and rollback evidence | Pending |
| Screenshots/logs/query plans | Pending |
| Measured performance | Pending |
| Untested areas and release decision | Pending |
