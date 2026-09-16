# eHealth audit expansion and view plan

Date: 2026-09-16  
Status: Proposed implementation plan; no application changes are included in this document.  
Companion: [Audit test plan](audit-expansion-test-plan.md)

## 1. Objective

Make eHealth activity traceable from platform administration through patient care: who performed an action, within which organization and facility, against which record, when, why, and with what outcome. Give authorized users a usable investigation view without exposing clinical information to every platform operator.

Success means an authorized investigator can trace consultation -> prescription -> individual medication outcomes, investigate an account change, and distinguish missing results from a failed audit request.

## 2. Implementation baseline

These observations are from the workspace implementation, not a production audit or a claim that the proposed features exist.

| Component | Existing behavior | Expansion needed |
| --- | --- | --- |
| `Frontend/src/platform/AuditPage.tsx` | Table with date, action, organization, operator, detail and IP/user-agent; action, organization and date filters | Error/retry state, complete action catalog, paging, search, event drawer, URL filters, timezone label |
| `PlatformAuditController` / `PlatformAuditService` | UTC calendar-day filtering; returns all matches ordered by createdAt | Bounded pagination; stable tie-breaker; exclusive end boundary; explicit timezone contract |
| `PlatformAuditLog` | Actor ID, organization ID, action, plain-text detail, time and request metadata | Target identity, structured changes, outcome, reason, correlation and historical actor attribution |
| Tenant `AuditLog` / `AuditLogService` | Entity reference, actor, facility, before/after JSON, request metadata; unpaginated listing | Authorized query endpoints, consistent event envelope, redaction and bounded queries |
| `OrganizationDetailPage.tsx` | Tenant audit card includes raw before/after values | Review authorization and response redaction before adding more clinical events; replace raw JSON with a safe summary and permission-controlled detail |
| Clinical services | Already emit patient, visit/queue, triage, consultation and pharmacy events | Verify completeness and enrich correlations; do not duplicate existing event writes |
| `RequestMetadata` | Uses the first X-Forwarded-For value when supplied | Trust forwarded addresses only through configured trusted proxies; validate/bound metadata |

Confirmed defects/gaps to address first:

- A failed platform audit request can be rendered as an empty activity list.
- The action dropdown omits backend events: clinic creation, organization mail settings changes, operator password resets and operator enable/disable.
- Browser-local timestamps and UTC date filtering can select different days. The backend uses `<=` for the next day's midnight; use `<`.
- Both audit readers can load an unlimited result set.
- The reviewed platform login failure/lockout paths do not append platform audit events.
- The platform service documents append-only intent without database-grant enforcement. Verify deployed grants before claiming protection.

## 3. Views and access boundaries

Routes and permissions below are proposals. Add permission definitions and backend enforcement before enabling navigation. Existing role names alone must not confer all audit permissions.

| View | Proposed location | Audience and data scope |
| --- | --- | --- |
| Platform audit | Existing `/platform/audit` | Authorized platform operators; platform administrative/security events only |
| Organization audit | New `/app/audit` | Organization administrators or designated auditors with `AUDIT_ORGANIZATION_READ`; scoped to their tenant and permitted facilities |
| Clinical record history | Patient record Audit tab and linked encounter/prescription history | Staff with `AUDIT_CLINICAL_READ` plus access to the underlying patient/facility; no blanket grant to all clinical staff |
| Export | Action within an authorized view | Separate `AUDIT_EXPORT` permission; export limited to the caller's readable fields and scope |

Platform access to tenant audit metadata must be explicitly scoped. Clinical payloads require a separate authorized support/investigation policy, not an automatic platform-role exception. Existing organization audit endpoints must enforce the same rules as new views. A hidden tab is not authorization.

## 4. View design

### 4.1 Platform and organization audit workspace

```text
Audit trail                                      Refresh   Export
Platform activity                                Updated 10:42 SAST

Search actor / record reference / event ID ...
Period [Last 7 days]  Action [All]  Outcome [All]  Operator [All]
Organization [All]   Facility [All, organization view]  More filters
Active filters: [Period ... x] [Action ... x]       Clear filters

When (SAST) | Activity + target | Organization/facility | Actor | Outcome
16 Sep ...  | Operator disabled| Ubuntu Health         | ...   | Success
            | Target: ...     |                       |       | View details

Showing 1–50 of ...                               Previous   Next
```

- Default period: last seven calendar days in Africa/Johannesburg; display the actual dates. Default page size 50; offer 25/50/100.
- Keep the main table concise. Move raw user-agent, IP, IDs and detailed changes into the drawer. Never rely on row color alone for meaning.
- Group action options into Access/security, Organizations/clinics, Staff/permissions, Patients, Queue/visits, Clinical and Pharmacy, limited to the current view.
- Source action options from a backend catalog with stable codes and labels, including historical/unknown codes. A quiet period must not remove options.
- Search supports stable event/record references and actor lookup. Do not search arbitrary clinical JSON. Keep patient names and clinical search terms out of shareable URLs.
- Preserve non-sensitive filters and paging in the URL; reset paging when filters change. Browser back restores the prior query.
- Distinguish initial loading, background refresh, empty dataset, no matches, forbidden access and request failure. Retain prior results on refresh failure, explicitly labelled stale.
- Show the active timezone, seconds in event details, and exact UTC timestamp on demand. Show unavailable metadata as 'Not recorded'.
- On narrow screens show stacked event cards; drawer becomes a full-width detail panel. Provide labelled controls, keyboard activation, visible focus, focus return, Escape-to-close and announced loading/errors.
- Phase 1 omits summary charts. Later counts must represent the complete authorized filter set, never just the current page.

### 4.2 Event details drawer

Display a plain-language summary, outcome, event code/ID, event and recorded timestamps, actor and target identities, organization/facility, reason, and approved before/after field changes. Add request/correlation IDs and IP/user-agent under technical details.

Provide Copy event ID and Open related record only where authorized. Permission-check related records independently. For old events display 'Not recorded' rather than inferring historical values from current records. Redact restricted fields on the server before returning data.

### 4.3 Clinical timeline

Group events by visit and link consultations, prescriptions and prescription items using explicit identifiers. Show existing signed/amended/entered-in-error events with reasons and retained versions where the clinical model supports them.

Pharmacy is item-based in the current workspace: individual items can be dispensed or marked out of stock, and out-of-stock items can later be dispensed. Show item outcomes and the prescription rollup separately. Do not interpret an out-of-stock event as collection or a terminal prescription outcome.

## 5. Event coverage backlog

Existing names below were found in service call sites. Proposed codes must be reconciled with a full inventory before implementation.

| Workflow | Existing examples | Required work |
| --- | --- | --- |
| Platform changes | Organization lifecycle, modules, clinic creation, mail settings, operator create/reset/enable/disable | Complete filters; record affected operator/clinic and approved structured changes; never log mail credentials |
| Authentication | Platform successful login and tenant LOGIN/PASSWORD_RESET | Add failed/denied login, lockout and relevant session events; allow unknown actors without inventing a user ID |
| Staff | STAFF_CREATED, STAFF_OFFBOARDED, employment/compliance/password events | Inventory permission/role changes; preserve actor versus affected staff identity |
| Patients | PATIENT_REGISTERED, PATIENT_UPDATED, PATIENT_ARCHIVED | Verify change completeness; add protected read/print/export access events without copying patient charts |
| Visits and queue | VISIT_CREATED; queue call/priority/reactivate/miss/complete/cancel and transfers | Correlate source/destination events and preserve reasons for overrides |
| Cross-organization migration | PATIENT_MIGRATED_OUT and destination writer audit | Verify paired destination event and correlation; each tenant sees only its authorized side |
| Triage/vitals | TRIAGE_ASSESSMENT_CAPTURED, TRIAGE_COLOUR_OVERRIDDEN, TRIAGE_ASSESSMENT_ENTERED_IN_ERROR | Preserve original/correction references and reasons; audit any future correction workflow |
| Consultations | CONSULTATION_DRAFT_CREATED, SIGNED, AMENDED, ENTERED_IN_ERROR | Verify updates to drafts as appropriate; correlate versions and prescription outcomes |
| Pharmacy | PRESCRIPTION_CREATED, PRESCRIPTION_ITEM_DISPENSED, PRESCRIPTION_ITEM_MARKED_OUT_OF_STOCK, PRESCRIPTION_PRESCRIBER_MESSAGED | Link item, prescription, visit and consultation; distinguish message request from confirmed delivery |
| Audit access/export | Coverage to inventory | Add audited detail access and export request/completion/failure; avoid recursive logging loops |

Print events must mean 'print requested' or 'document generated'. Browser print callbacks cannot prove that paper was printed or collected. Read events must describe server-authorized record retrieval, not claim that a person read the screen. Avoid emitting false successful access events for denied requests.

## 6. Backend and storage design

### 6.1 Versioned event envelope

Keep platform and tenant storage boundaries; extend each through additive migrations and a common serialization contract.

- Event ID, schema version, stable action code, category and outcome (`SUCCESS`, `FAILED`, `DENIED`, with `UNKNOWN` for legacy records).
- Occurred-at and recorded-at UTC instants. Use an injected clock.
- Actor kind (`USER`, `PLATFORM_OPERATOR`, `SYSTEM`, `UNKNOWN`), stable actor ID, approved identity snapshot; keep current identity separate.
- Target type/ID/reference; organization and facility where appropriate.
- Optional patient/visit/consultation/prescription/item links, restricted to authorized scopes.
- Reason code and bounded safe text; allowlisted structured changes; correlation ID and request ID.
- Validated/bounded request metadata. User-agent is client-supplied information, not a verified device identity.

Keep legacy text readable. Do not manufacture before/after values, actor snapshots, outcomes or correlations for old rows. Use null/unknown and label them honestly.

### 6.2 Query contract

Extend the existing platform endpoint and introduce tenant-scoped list/detail endpoints. Proposed filters: action/category, outcome, actorId, permitted organization/facility, target type/reference, date range, cursor and limit.

Use cursor pagination ordered by `(createdAt DESC, id DESC)`, with a first-page snapshot boundary so concurrent inserts do not duplicate/skip the existing browse set. Limit is 50 by default, maximum 100. Return `items`, `nextCursor`, `hasMore`, `asOf`; provide an authorized count separately if needed. UI Previous keeps prior cursors; never promise arbitrary page jumps without backend support.

Convert selected calendar dates using the explicit view timezone, then query `[start, next-day-start)` in UTC. Validate ranges and reject invalid cursors/limits. Bind cursors to filters and scope; reauthorize every request.

Create indexes from measured query patterns, beginning with time/ID and organization/facility/actor/action plus time as justified. Apply tenant indexes via tenant Flyway migrations. Inspect query plans on representative data.

### 6.3 Reliability and protection

- Successful state-changing actions and their audit event commit atomically in the same database transaction where possible; rollback must not leave a false success event.
- Failure/denial events require a durable path outside the rolled-back business transaction. Do not relax authentication when auditing fails; report audit delivery failures operationally.
- Reads must be logged before returning protected data under the chosen policy. Define an approved outage behavior before enabling read auditing; never silently drop events.
- Cross-schema or external delivery workflows need correlation and a transactional outbox or equivalent durable retry mechanism. Deduplicate by event ID; make retries observable.
- Restrict runtime UPDATE/DELETE on audit tables; migrations use a separate privileged role. Document retention/archive operations separately and test with actual runtime credentials.
- Allowlist change fields, exclude secrets/tokens/message bodies and unnecessary medical details; apply field-level authorization to clinical differences.
- Configure trusted proxies before relying on forwarded IP addresses. Bound attacker-controlled text and display it as text.
- Set a documented retention/archive schedule with the organization's records/privacy owner. This plan does not prescribe a legal retention period.

## 7. Exports and monitoring

Phase 4 adds authorized CSV export of the entire filtered result, not only the displayed page. Record requester, scope, filter snapshot, result count, generated time and outcome. Use bounded synchronous exports for small results and jobs for larger ones; set limits before release. Recheck authorization at download time, expire files, and neutralize spreadsheet formula injection.

Later monitoring can alert on repeated login failures, privileged account changes and audit-write failures. Define thresholds, deduplication, recipients and acknowledgement behavior before enabling alerts. Do not notify real recipients during tests.

## 8. Delivery sequence and acceptance gates

| Phase | Deliverables | Acceptance gate / test IDs |
| --- | --- | --- |
| 0 — Inventory and access design | Inventory every event producer/reader; field-redaction matrix; role/facility policy; baseline measurements | Existing versus proposed coverage signed off; AT-01, AT-14, AT-15 |
| 1 — Platform view and correctness | Error handling, catalog, timezone fixes, paging, search/operator filters, URL state, responsive drawer | AT-02 through AT-10 and AT-25 pass; no cross-scope data returned |
| 2 — Event integrity | Versioned fields, targets/outcomes, login failures, proxy handling, runtime protection and transactional guarantees | AT-11 through AT-19, AT-26, AT-27 pass; legacy records remain readable |
| 3 — Organization and clinical views | Permission-gated audit workspace/timeline; visit and item-level pharmacy correlation; scoped access events | AT-14, AT-15, AT-20 through AT-24 pass; end-to-end workflow demonstrated |
| 4 — Export and operations | Authorized exports, retention/archive procedures, monitoring and operational runbook | AT-28 through AT-32 pass; approved download/outage/retention policies |

Phase 1 can proceed after the Phase 0 access review; Phase 3 must not expose richer clinical data before Phase 2 redaction and authorization are ready. Export and alerts are separate features, not prerequisites for the initial view improvement.

## 9. Implementation map

- Frontend: `src/platform/AuditPage.tsx`, `src/platform/OrganizationDetailPage.tsx`, `src/shared/api/platform.ts`; proposed shared audit filters/table/drawer, organization audit route and patient timeline components.
- Backend platform: `PlatformAuditController`, `PlatformAuditService`, `PlatformAuditLog`, producer services and repositories.
- Backend tenant: `core/audit`, identity/patient/visit/triage/consultation/pharmacy producers; security/permission definitions and `RequestMetadata`.
- Database: additive control and tenant Flyway migrations; inventory production schema/grants first.
- Tests: backend service/security/PostgreSQL integration tests; frontend browser tests consistent with existing `Frontend/tests/*.smoke.mjs`.

## 10. Rollout and open decisions

Deploy additive storage changes before producers/readers; keep old consumers compatible during the transition. Enable new views by permission or feature flag after validation. Roll back UI/features without deleting collected events. Publish coverage start dates; new capture does not reconstruct missing historical events.

Decisions required before the dependent phase: designated auditor roles and facility scope; support access to clinical history; retention/archive period; protected-read outage behavior; permitted before/after fields; export size/expiry; alert recipients and thresholds. These are implementation decisions to resolve, not blockers to documenting or delivering Phase 1 correctness fixes.

Reference: [OWASP Logging Cheat Sheet](https://cheatsheetseries.owasp.org/cheatsheets/Logging_Cheat_Sheet.html), particularly event attributes, sensitive-data exclusion, verification and log protection. This document is an engineering plan, not a certification of regulatory compliance.
