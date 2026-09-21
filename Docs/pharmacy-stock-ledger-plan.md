# Pharmacy stock ledger — scope and implementation plan

Date: 2026-09-17  
Status: **Phase 1 implemented** (2026-09-17) — product catalog, batches,
receiving and the ledger core are real and running; see "Phase 1
implementation notes" at the end of this document for what shipped, what
was deliberately simplified, and what's still open for Phase 2+.  
Module: Existing `PHRM` — Pharmacy Dispensing & Stock  
Quick handoff: [Compact application context](pharmacy-stock-ledger-context.md)  
Related: [Audit expansion plan](audit-expansion-plan.md)

## 1. Purpose

Give each pharmacy an accurate record of products, quantities, batches, expiry dates and stock movements. Authorized staff should be able to answer:

- What do we have, where is it, and how much can be dispensed?
- Which batch expires next, and which stock needs to be held or removed?
- Who added, dispensed, transferred, adjusted or disposed of stock, when, and why?
- What is low or out of stock, and which outstanding prescriptions may be affected?
- Can we export a complete stock balance or movement history?

The ledger permanently records stock movements. Product metadata, balance projections and clinical audit events serve different purposes. Editing a product must never silently change its quantity.

## 2. Current application baseline

The reviewed workspace has React/TypeScript/Vite in `Frontend/`, Spring Boot in `Backend/`, PostgreSQL with tenant schemas, and pharmacy at `/app/pharmacy`.

Existing pharmacy behavior includes prescriptions, item-level dispensing and out-of-stock outcomes. Statuses are `PENDING`, `PARTIALLY_DISPENSED`, `DISPENSED` and `OUT_OF_STOCK`. The partial status currently describes a rollup across items, not a partially supplied quantity within one item. Items carry a manually entered drug name, dosage and integer quantity; no confirmed catalog-product/batch link was found in the reviewed flow.

Facilities include `CLINIC`, `HOSPITAL`, `STORE` and `PHARMACY`. `PHRM` permissions currently use `VIEW` / `MANAGE`; dispensing also checks staff dispensing eligibility. Reuse the existing tenant audit service and prescription event producers.

No product catalog, batch balance or stock movement ledger was found in the reviewed pharmacy code. Confirm the latest branch before implementation. The repository also has `fr/`; this plan targets the active `Frontend/` application.

## 3. Release scope

| Capability | First stock release | Later extension |
| --- | --- | --- |
| Products | Add/edit catalog, barcode field, search, archive/reactivate, facility assortment | Multiple packaging variants and bulk import |
| Receipts | Product, batch, expiry, location, quantity, source/delivery reference and receiver | Purchase orders and supplier integrations |
| Ledger | Opening balance, receipt, dispense, adjustment, hold/release, write-off, reversal | Cost valuation and financial integration |
| Expiry | Batch tracking, dispense block, configurable warnings, disposal worklist | Advanced shelf-life rules and cold-chain sensors |
| Availability | Physical/available/blocked, low stock and out of stock | Reservations, forecasts and reorder suggestions |
| Accountability | Authenticated actor, timestamps, reason, immutable posted transaction | Configurable approval thresholds/electronic witnessing |
| Dispensing | Explicit product/unit mapping; full item quantity allocated across batches | Partial quantity supply within a prescription item |
| Views | Overview, products, stock, ledger, expiry, counts and CSV exports | Advanced analytics and external notifications |
| Transfers | Design now; deliver after core stock accuracy is stable | Cross-organization transfers and supplier returns |

First release excludes prescribing advice, automatic medicine substitution, automatic purchasing, billing, statutory controlled-medicine registers, compounding, patient-return-to-sale decisions and vaccine cold-chain management. These need separate workflows and access rules.

## 4. Adding, editing and removing products

### Product fields

| Field | Rule |
| --- | --- |
| Product ID | Generated immutable identifier |
| Code / SKU | Required; unique within organization after normalization |
| Display name | Required and searchable |
| Generic / ingredient name | Supported and searchable where applicable |
| Strength and dosage form | Required for relevant medicines; never inferred from name |
| Category | Medicine or supply, with configured subcategories |
| Base stock unit | Required: tablet, capsule, bottle, vial, sealed pack or each |
| Pack size | Optional positive integer conversion; e.g. 1 box = 30 tablets |
| Barcode / GTIN | Optional; uniqueness must follow the packaging model |
| Manufacturer | Optional product reference; captured for lot identity as needed |
| Batch/expiry tracking | Explicit flags; medicines default to both; exceptions follow approved product policy |
| Storage instructions | Descriptive; does not imply monitored temperature compliance |
| Active / archived | Archive prevents new use while keeping history |
| Added by / at | Session-derived staff ID and server timestamp, with recorded name |
| Last changed by / at | Metadata attribution; earlier changes retained in audit |

Products belong to the organization catalog. A facility assortment record specifies which products each facility stocks, its reorder threshold and target quantity. Products never stocked at a facility must not automatically generate out-of-stock alerts there.

### Add workflow

1. Search existing code/name/barcode to reduce duplicates.
2. Enter identity, medicine attributes, unit and tracking requirements.
3. Review the unit: distinguish tablets from boxes and bottles from millilitres.
4. Save the product; derive creator from authentication, not a name typed by the user.
5. Add to the selected facility assortment.
6. Offer Receive stock. Product creation alone leaves quantity at zero.

### Editing and removal

- Version-check metadata changes and audit changed fields.
- Freeze base unit/tracking model after the first posted movement. A material unit/strength/form change creates a new product or variant.
- Receipt lines preserve entered packs, conversion and resulting base quantity. New packaging configuration must not reinterpret old transactions.
- 'Remove product' means archive with reason/actor/time. Before archiving require no physical balance in any bucket, no in-transit stock and no unresolved mapped prescription obligation. Resolve/remap obligations first.
- 'Remove stock' means a recorded issue/write-off/adjustment with a reason, never deletion of the product or history.
- Posted ledger entries and receipts cannot be edited/deleted. Corrections use linked reversal/replacement movements. Draft receipts may be edited/cancelled before posting.

## 5. Quantities, units and availability

### Quantity model

First release uses integer base-unit quantities and non-negative balances. Input quantities must be positive; the server derives the movement sign. Do not use floating-point arithmetic.

Example: receive 3 boxes x 30 tablets = 90 tablets; dispense 20 tablets; balance = 70 tablets. Show the authoritative base unit and optionally the packaging equivalent.

Track liquids as whole bottles initially unless a separately approved fractional-volume model is implemented. Prescription dosage text is not a stock conversion. Never silently interpret a quantity of 5 as bottles, millilitres or packs.

| Quantity | Meaning |
| --- | --- |
| Physical on hand | Stock physically at the location, including held/damaged/expired quantities awaiting removal |
| Eligible to dispense | Released stock, active product, no recall/hold, permitted by expiry rule |
| Blocked on hand | Physical stock excluded from dispensing; do not double-count overlapping reasons |
| In transit | Dispatched but not received; outside both locations' physical balances |
| Reserved | Deferred; introduce only with explicit allocation/release rules |

Release 1 available quantity equals eligible-to-dispense quantity. Later reservations are subtracted exactly once. Never sum incompatible units across unrelated products into a 'total medicines' quantity.

Per active facility assortment product:

- Out of stock: available = 0.
- Low stock: 0 < available <= reorder threshold.
- In stock: available > threshold, or positive availability when no threshold is configured.
- Not stocked / archived: separate states, excluded from routine shortage counts.

Expiry and blocked labels are additional information. Example: '20 on hand / 0 available — all stock expired'.

## 6. Batches and expiry

A tracked lot contains product/manufacturer identity, batch number, expiry value and precision, recorded expiry policy, creator and timestamp. The same batch may exist at multiple locations with separate balances.

- Preserve printed batch/expiry text alongside normalized data.
- Conflicting expiry for the same product/manufacturer/lot requires review; do not silently merge or create a separate lot solely to hide the conflict.
- Missing expiry on an expiry-required medicine prevents release for dispensing. Authorized exception receipts may enter quarantine.
- Store full dates where supplied. For month/year labels retain precision and apply a documented policy approved before go-live; do not fabricate an apparently exact manufacturer date.
- Proposed full-date rule: usable through the recorded date, blocked from the next day's start in the facility timezone. Confirm label interpretation and minimum remaining shelf-life policy before launch.
- Check expiry synchronously during dispensing. A reminder job is not the mechanism that prevents expired issues.
- Expiry changes eligibility, not physical quantity. Stock stays on hand until a documented disposal/removal movement.
- Proposed warning windows: 30/60/90 days, configurable. Use non-overlapping chart buckets and positive on-hand batches.
- Suggest FEFO (first expiry, first out) among eligible batches; break ties deterministically. A permitted FEFO override needs a reason and never permits expired, held or recalled stock.
- Restrict posted-batch expiry corrections to an audited review workflow retaining the original value. Ordinary editing must not revive expired stock.

FEFO and batch/expiry traceability are informed by [WHO warehouse and inventory guidance](https://emanual.who.int/p06/s06_n/Pages/Home.aspx). Exact software boundaries and warning windows above are proposed application rules.

## 7. Ledger and posting rules

### Required transaction data

Transaction reference/sequence; tenant/facility/location; product/batch; type; entered quantity/unit/conversion; signed base-unit entries; per-account balance before/after; effective and recorded timestamps; session actor ID and recorded name; reason code/note; source reference; correlation/idempotency key; reversal reference; approval actor/time when required.

Display product 'Added by' separately from receipt 'Received by / posted by'. A product creator is not necessarily the stock receiver or dispenser. Preserve historical attribution after renaming/offboarding staff.

| Movement | Effect | Required context |
| --- | --- | --- |
| Opening balance | Increase | Cutover/count reference, batch, expiry, approver |
| Receipt | Increase at location | Source/delivery reference, batch, expiry, quantity, receiver |
| Dispense | Decrease eligible batches | Prescription item, actual stock facility, allocations, eligible dispenser |
| Positive/negative adjustment | Increase/decrease | Reason, evidence/reference and approval |
| Hold/release | Paired decrease/increase between buckets | Account/batch, quantity, reason, authorized actor |
| Write-off | Decrease physical stock in relevant bucket | Expired/damaged/lost reason and disposal/removal reference |
| Reversal | Opposite linked entries | Original transaction, reason and authorization |
| Transfer dispatch/receipt | Source -> in transit -> destination | Transfer reference and separately attributed steps |

Drafts/rejections have no stock effect. Failed dispensing is not a negative movement. A hold changes availability without changing total physical stock.

Posting sequence:

1. Authorize tenant, facility, module and operation; derive actor from session.
2. Validate product/unit, tracking, batch state, expiry and source reference.
3. Lock affected stock accounts in a deterministic order; re-read balances inside the transaction.
4. Reject insufficient stock; no account may go negative.
5. Atomically write ledger entries, update balance projections, update linked dispensing state and append audit events.
6. Commit, then refresh affected stock/dashboard/prescription queries.

Require idempotency keys on posting commands, bound to tenant, operation/actor and request-body hash. Same key/body returns the original result; changed body is rejected. Enforce completed-item allocation uniqueness at database level, not just in UI checks.

A receipt already consumed cannot be reversed into negative stock. Resolve dependencies or post an authorized correction. Reversing inventory must not erase a clinical dispensing record.

All-time balance equals the sum of signed posted entries, including opening-balance entries exactly once, for each location/product/batch/bucket account. For a period statement, closing balance equals the derived balance before the period plus entries posted during that period. Running balances use server sequence order. Display both effective and recorded times; first release does not allow arbitrary backdating of quantity effects.

## 8. Receiving, counts and transfers

### Receiving

Receipt header: source/supplier, delivery reference, receiving location. Lines: product, batch, expiry, packs, conversion, base quantity. Review before posting; flag duplicate delivery references for review according to source policy. Incomplete traceability/expiry cannot enter released stock.

### Stock counts

Capture a count session's location and ledger sequence with expected quantities. Staff enter physical counts by batch/bucket. Calculate variance; require reason/approval before posting adjustments. If later movements invalidate the snapshot, reconcile or recount; never overwrite a live balance with a stale count. Zero variance needs no quantity entry.

### Transfers (after core release)

Draft -> dispatched -> partially received/received. Cancel only before dispatch; later cancellation needs a return flow. Dispatch decreases source physical and increases in transit. Receipt decreases in transit and increases destination physical. Never credit destination stock at dispatch.

Record dispatched/received/damaged/outstanding quantities, actors and times. In-transit loss is an authorized write-off. Initially support one tenant only; cross-organization transfers need a separate design.

## 9. Prescription integration and out of stock

The existing prescription facility comes from the visit; it is not necessarily the stock-holding pharmacy. Add an explicit authorized dispensing facility/location to stock-backed dispensing; retain original visit/prescription references.

1. Link new items to catalog products and explicit prescribed quantity units where the prescribing workflow supports this.
2. Keep legacy free-text items readable. Require an authorized pharmacist to map product/unit explicitly before stock-backed dispensing, with actor/reason. No fuzzy-name deduction or automatic substitution.
3. Display available quantity, eligible batches and FEFO suggestions.
4. A full item may span multiple batches; store allocations linking batch movements to that item.
5. Existing 'dispense all pending' must preflight/post selected items atomically, or direct the user to dispense eligible items individually. Never silently partially post a bulk request.
6. Retain current dispensing-eligibility checks; stock-management permission alone is insufficient.
7. Prescription creation and marking out of stock do not affect stock quantity.
8. Receiving stock may surface affected outstanding items but must not automatically dispense them or erase earlier shortage events.
9. Distinguish insufficient quantity from zero availability: '8 available / 20 required' is not zero stock.
10. Quantity-partial dispensing within an item is deferred; the existing prescription rollup does not implement it.

The stock out-of-stock list is computed from accounts. Prescription-item OUT_OF_STOCK records a clinical/operational outcome; show both and the time of the recorded outcome.

## 10. Permissions and accountability

Current permissions are coarse `PHRM:VIEW` / `PHRM:MANAGE`. The capabilities below are proposed additions, not existing permissions. Implement server enforcement through the permission service, including facility scope.

| Capability | Typical assignment to confirm | Scope |
| --- | --- | --- |
| STOCK_VIEW | Pharmacist, authorized stock clerk, designated auditor | Catalog, balances, batches, ledger and dashboard |
| PRODUCT_MANAGE | Pharmacy manager/catalog administrator | Add/update/archive metadata |
| STOCK_RECEIVE | Authorized receiving staff | Post permitted receipts |
| STOCK_ADJUST / STOCK_APPROVE | Separate designated staff/manager | Corrections and approvals; prevent self-approval where required |
| STOCK_DISPOSE | Authorized pharmacy/stock manager | Approved disposal/write-off |
| STOCK_TRANSFER | Authorized source/destination staff | Dispatch/receive within assigned facilities |
| STOCK_EXPORT | Designated reporting users | Export readable facility data only |
| Existing dispensing authorization | Eligible pharmacist with current permission checks | Stock-backed prescription dispensing |

Keep inventory movements in the ledger and relevant user actions in `AuditLogService`. Proposed events: PRODUCT_CREATED, PRODUCT_ARCHIVED, STOCK_RECEIVED, STOCK_ADJUSTED, STOCK_HELD, STOCK_RELEASED, STOCK_DISPOSED, STOCK_COUNT_POSTED, STOCK_TRANSFER_DISPATCHED, STOCK_TRANSFER_RECEIVED, STOCK_REVERSED and STOCK_EXPORTED.

General stock reports exclude patient identifiers. A prescription reference does not confer access to its patient chart. Runtime ledger writes should be append-only; maintenance privileges remain separate.

## 11. Dashboard and page design

Preserve `/app/pharmacy` as the current dispensing queue. Add shared pharmacy navigation:

`Overview | Dispensing | Stock | Products | Ledger | Expiry | Stock counts`

| Route | View |
| --- | --- |
| `/app/pharmacy` | Existing dispensing queue |
| `/app/pharmacy/overview` | Stock dashboard |
| `/app/pharmacy/stock` | Facility product balances and batch drill-down |
| `/app/pharmacy/products` | Catalog and Add product |
| `/app/pharmacy/products/:productId` | Details, batches, ledger and audit |
| `/app/pharmacy/ledger` | Movement history |
| `/app/pharmacy/expiry` | Expired/expiring/held batch worklist |
| `/app/pharmacy/counts` | Count sessions and variance review |
| `/app/pharmacy/transfers` | Later transfer workflow |

### Dashboard

```text
Pharmacy overview                      Facility [Main pharmacy]  Refresh
As of 17 Sep 2026, 09:30 SAST            Receive stock   Export

[Products stocked] [Out of stock] [Low stock] [Expiring in 30 days]

Needs attention                         Stock activity
Product | Available | Reason | Action   Receipts / dispensing / adjustments

Expiring batches                        Outstanding prescription items
Product | Batch | Expiry | Qty          Product | Required | Available
```

Metric definitions:

- Products stocked: active facility assortment, not the entire organization catalog.
- Out/low stock: mutually exclusive based on available quantity and threshold.
- Expiring in 30 days: count of positive physical batches in the window; unit-aware quantities in drill-down, never a mixed-unit total.
- Blocked stock: affected products/batches with reasons; no double-counting.
- Today's receipt/dispense activity: posted transaction or item counts, explicitly labelled. Separate reversals and exclude drafts.
- Cards use the full authorized scope and a consistent `asOf`/timezone. Clicking a metric applies its filter to the relevant list.

### Stock, ledger and forms

Stock table: product/code, strength/form, available, physical, unit, reorder level, next eligible expiry, status and actions. Expand to batch/location/bucket balances.

Ledger table: time, movement reference/type, product, batch, location, quantity in/out, balance after, unit, staff member and reason/reference. Running balance is per stock account; never combine unlike products into one balance. A product statement computes its own scoped opening/closing balances.

Movement detail panel: actor/approval, source document, entered/base units and conversion, balance before/after, linked dispense/transfer, reversal chain.

Receive stock and adjustment forms show a review step before posting, explicit quantity units and inline errors. Mobile cards, keyboard access, accessible status labels, loading/error/empty states and stale-data indicators are required. API failure must not render as a zero balance. Destructive-looking actions use precise labels such as Archive product or Dispose stock.

## 12. Filters and search

| View | Server-side filters |
| --- | --- |
| Products | Name/code/barcode, generic name, strength/form, category, active/archived, creator, created date |
| Stock | Facility/location, product/category, available/low/out, batch, tracking state, expiry window |
| Ledger | Date range, product/batch, movement type, location, actor, source/reference, reversal state |
| Expiry | Expired, expires today, 0–30/31–60/61–90 days, facility, product, hold state, positive stock |
| Counts | Location, workflow status, creator, count date |
| Transfers | Source/destination, status, product/batch, outstanding receipt date |

Use bounded server pagination and stable ordering. Search covers the filtered dataset, not just the current page. Preserve non-sensitive filters in the URL; reset pagination on change; provide Clear filters and date shortcuts. Facility defaults must come from an authorized assignment or explicit selection, not the first arbitrary facility.

Store timestamps in UTC; interpret/display date ranges using the selected facility timezone, initially proposed as Africa/Johannesburg. Use inclusive start/exclusive end. Return applied scope/timezone with reports.

## 13. Exporting

First-release CSV reports:

1. Stock balances: physical/available/blocked and base units.
2. Batch/expiry report: location, state, lot, date/precision and quantity.
3. Ledger: selected period/scope with source references and staff attribution.
4. Low/out-of-stock worklist: thresholds and reporting time.
5. Count variance report once counts are implemented.

Include organization, authorized facility scope, filters, generated by/at, timezone, snapshot/cutoff, report type and row count. Period statements include opening/closing balances derived from all applicable movements, not visible rows alone.

Export the complete filtered dataset. Exceeding a synchronous limit must return an explicit message or use an asynchronous job, never silent truncation. Recheck download permissions; expire generated files; audit exports; neutralize spreadsheet formula prefixes and correctly quote commas/quotes/newlines/Unicode. Use meaningful report/timestamp filenames. Exclude patient identifiers and unnecessary clinical data from general exports.

PDF stock cards and XLSX are later enhancements. Cost valuation, tax and accounting reports need a separately agreed costing model.

## 14. Proposed data structure

Inventory belongs in tenant schemas. Enforce facility scope inside each tenant as well.

| Table / aggregate | Contents |
| --- | --- |
| pharmacy_products | Catalog identity, base unit/tracking flags, active state, creator/time/version |
| pharmacy_facility_products | Facility assortment, reorder/target levels and active stocking policy |
| pharmacy_stock_locations | Facility, location/bin code/name and active state |
| pharmacy_batches | Product/manufacturer/lot identity, expiry value/precision and status history references |
| pharmacy_stock_accounts | Unique product + batch + location + bucket, projected quantity/version |
| pharmacy_stock_transactions | Type/reference/source, actor/time, idempotency/body hash, reversal/approval links |
| pharmacy_stock_entries | Immutable signed account quantities, sequence, balance before/after, transaction FK |
| pharmacy_receipts / receipt_lines | Draft header/lines, supplier/reference, pack inputs and posted transaction link |
| pharmacy_dispense_allocations | Prescription item, batch/stock entry, dispensed quantity and mapping |
| pharmacy_stock_counts / count_lines | Snapshot sequence, expected/counted quantities, variance/reviewer/adjustment |
| pharmacy_transfers / transfer_lines | Later source/destination/in-transit lifecycle |
| pharmacy_export_jobs | Later asynchronous export/download lifecycle |

Enforce foreign keys, normalized unique product/location codes, unique account keys and movement/idempotency references, positive input and non-negative balance constraints. Ledger entries are signed integers. Handle untracked products explicitly: use a non-null inventory-lot identity for account uniqueness, rather than relying on nullable batch uniqueness behavior.

Batch-level recalls/holds can block eligibility across accounts. Bucket transfers record quantity-specific holds. Keep both concepts distinct; never subtract an overlapping restriction twice. Record authorization/reason for releases.

A reconciliation job compares balance projections with entries and reports mismatches; it does not silently rewrite history. Index location/product/batch and ledger sequence/time according to measured query patterns.

## 15. Proposed API surface

Keep existing `/api/v1/prescriptions` endpoints. Add stock APIs under `/api/v1/pharmacy`:

| Endpoint | Purpose |
| --- | --- |
| `GET/POST /products` | Search/add catalog |
| `GET/PATCH /products/{id}` | Read/update permitted metadata with version check |
| `POST /products/{id}/archive` / `/reactivate` | Lifecycle with reason |
| `GET /stock` / `GET /products/{id}/batches` | Authorized balances/batches |
| `GET /ledger` / `GET /transactions/{id}` | History/detail |
| `POST /receipts` / `PATCH /receipts/{id}` | Draft receiving |
| `POST /receipts/{id}/post` | Idempotent posting |
| `POST /adjustments` / `/holds` / `/releases` / `/write-offs` | Explicit authorized movement operations |
| `POST /transactions/{id}/reverse` | Checked linked reversal |
| `GET /dashboard` / `/expiry` / `/out-of-stock` | Metrics/worklists |
| `POST /counts`, `POST /counts/{id}/submit`, `/approve`, `/post` | Count workflow |
| `GET /exports/{reportType}` | Bounded complete synchronous report |
| `POST /export-jobs` / `GET /export-jobs/{jobId}` | Later jobs, avoiding report-type/ID route ambiguity |

Stock-backed item dispensing extends the current command with mapping, stock facility/location, quantity/unit and allocations. Coordinate frontend/backend rollout behind an inventory-readiness flag. Do not create a second independently posting dispensing path.

Validate business rules server-side. Return actionable insufficient-stock, expired-batch, invalid-mapping and stale-version errors. Use documented conflict/validation/permission responses consistent with existing exception handling.

## 16. Application structure and implementation map

```text
E-health/
├─ Frontend/                               ACTIVE web application
│  └─ src/
│     ├─ app/router.tsx                     Existing routes; add pharmacy views
│     ├─ app/components/Sidebar.tsx         Existing pharmacy navigation entry
│     ├─ pharmacy/
│     │  ├─ PharmacyQueuePage.tsx           Existing dispensing queue
│     │  ├─ PrescriptionPrintPage.tsx       Existing prescription print
│     │  ├─ PharmacyLayout.tsx              NEW navigation/facility scope
│     │  ├─ PharmacyDashboardPage.tsx       NEW overview
│     │  ├─ products/                      NEW list, form, details
│     │  ├─ stock/                         NEW balances, batches, receipts
│     │  ├─ ledger/                        NEW movement list/detail
│     │  ├─ expiry/                        NEW expiry/hold/disposal worklist
│     │  ├─ counts/                        NEW count/review views
│     │  └─ transfers/                     LATER transfer flow
│     ├─ shared/api/pharmacy.ts            Existing prescription client/types
│     ├─ shared/api/pharmacyStock.ts       NEW inventory client/types
│     └─ shared/components/               Reuse form/button/toast components
├─ Backend/src/main/
│  ├─ java/co/ehealth/platform/
│  │  ├─ pharmacy/                         Existing prescription domain
│  │  │  └─ stock/                         NEW inventory domain
│  │  │     ├─ product/                    Catalog/assortment
│  │  │     ├─ batch/                      Lot identity/expiry/holds
│  │  │     ├─ ledger/                     Posting, entries, projections
│  │  │     ├─ receipt/                    Receiving drafts/posting
│  │  │     ├─ count/                      Variances/approval/posting
│  │  │     ├─ reporting/                  Metrics/filter/export queries
│  │  │     └─ transfer/                   LATER transfer lifecycle
│  │  ├─ facility/                         Reuse facilities; add stock locations
│  │  ├─ identity/                         PermissionService/StaffService
│  │  └─ core/audit/                       Reuse AuditLogService
│  └─ resources/db/migration/tenant/       NEW additive Flyway migrations
├─ Backend/src/test/                      NEW domain/database/security tests
├─ Frontend/tests/                        NEW browser workflow tests
├─ Docs/                                 Plan and compact handoff
└─ fr/                                   Separate existing tree; not target
```

Dependency direction: view -> typed API -> controller -> posting/query service -> repository. Existing `PrescriptionService` calls the stock posting service inside the dispensing transaction. The ledger service owns quantity effects; controllers/UI must not update balances directly.

Allocate the next available Flyway versions at implementation time. Do not edit applied migrations or assume an unused version number.

## 17. Delivery phases and acceptance gates

| Phase | Deliverable | Completion gate |
| --- | --- | --- |
| 0 — Rules | Units/expiry, facility scope, capability matrix and cutover policy | Definitions agreed; existing behavior inventoried |
| 1 — Catalog/receipt | Products, locations, batches, receiving, opening balances, stock list | Correct product/batch balances and creator/receiver attribution |
| 2 — Accuracy | Immutable ledger, holds/disposal, adjustments, counts, reconciliation | Non-negative balances; concurrency/idempotency/reversal tests pass |
| 3 — Dispensing | Explicit mapping, batch allocation and atomic deduction | Prescription, stock and audit agree; bulk actions atomic |
| 4 — Operations | Dashboard, filters, expiry worklists and CSV exports | Full-scope metrics reconcile; expiry/export tests pass |
| 5 — Extensions | Transfers, notifications, imports/partial quantities as approved | Stock conserved across source/in-transit/destination |

Do not enable stock-backed dispensing until mappings, actual opening counts, concurrency and expiry checks are ready. Use per-facility inventory-readiness state. During migration, explicitly label legacy dispensing as not inventory-backed; do not imply historical stock movements were captured.

Cutover: count by batch/location, record ledger start time, post approved openings, reconcile outstanding prescriptions, then enable stock-backed operations. Prescription status alone cannot reconstruct past stock. After live posting, rollback must not silently reopen untracked dispensing; retain ledger data and follow reconciliation/recovery procedures.

## 18. Acceptance and test checklist

| ID | Scenario | Expected result |
| --- | --- | --- |
| STK-01 | Duplicate code/barcode or invalid unit | Validation; no duplicate product |
| STK-02 | Add product; receive 3 packs x 30 | Initial zero; exactly 90 units with creator/receiver attribution |
| STK-03 | Rename/offboard receipt actor | Original actor ID/recorded identity remains available |
| STK-04 | Archive positive/blocked/in-transit stock | Block with actionable reason; preserve history |
| STK-05 | Receive two expiry batches | Separate balances; FEFO selects earliest eligible |
| STK-06 | Conflicting expiry for same lot | Review/quarantine; no silent normal release |
| STK-07 | Cross expiry midnight with reminder job stopped | Dispense blocked; physical quantity unchanged until removal |
| STK-08 | Hold 10 of 30 units | Physical 30, available 20; paired entries reconcile |
| STK-09 | Two dispensers request last stock | No negative stock or duplicate allocation |
| STK-10 | Retry receipt/dispense with same key | Same result/no second movement; changed body rejected |
| STK-11 | Audit or stock write fails during dispense | Roll back whole transaction; no falsely completed item |
| STK-12 | One selected bulk item lacks stock | No silent partial bulk posting |
| STK-13 | Legacy item lacks mapping/unit | Require authorized mapping; no name guessing |
| STK-14 | Replenish previously unavailable product | Stock alert updates; no automatic prescription dispense |
| STK-15 | Movement after count snapshot | Reconcile/recount before adjustment |
| STK-16 | Reverse consumed receipt | Reject unsafe reversal; preserve correction trail |
| STK-17 | Cross-tenant/wrong-facility query/export | Server denies; no data/count/file leakage |
| STK-18 | Dashboard/search span many pages | Whole authorized dataset covered; metrics reconcile |
| STK-19 | Oversized/formula-containing CSV | Explicit refusal/job, no truncation, safe quoted cells |
| STK-20 | Transfer 20; receive 15; damage 2; 3 pending | Source/in-transit/destination reconcile; actors recorded |
| STK-21 | Batch both held and expired | Availability excluded once; blocked quantity not doubled |
| STK-22 | Mixed tablet/bottle/pack reports | No meaningless combined quantity; units explicit |
| STK-23 | Mobile, keyboard, dark mode, API failure | Usable controls; no fake zero stock or clipped errors |
| STK-24 | Upgrade old tenant and provision new one | Schema works, old prescriptions readable, no invented history |

Use service tests, real PostgreSQL locking/transaction/migration tests, endpoint security tests and browser flows with synthetic data. UI mocks alone cannot prove stock integrity. Set performance targets against representative products/batches/facilities and inspect query plans.

## 19. Decisions before implementation

- Who receives, adjusts, approves and disposes? Which actions require a second person?
- Which facilities/locations hold stock and which dispense it?
- Which product units launch first, especially liquids and packs?
- What is the approved month-only expiry/minimum shelf-life/correction policy?
- Who reviews existing prescription-to-product mappings?
- Who approves opening counts and when does each facility cut over?
- What export volume requires a job and how long are files retained?
- Is supplier/purchase-order management needed now or later?

Recommended first slice: one pharmacy, a reviewed catalog, opening stock by batch, receipts, immutable ledger and stock-backed item dispensing. Expand after balances reconcile reliably.

## Phase 1 implementation notes (2026-09-17)

What actually shipped, scoped to exactly this document's "Recommended
first slice" (product catalog, batches, receiving, immutable ledger) —
Phase 3's dispensing integration, Phase 2's holds/adjustments/counts, and
Phase 4/5 (dashboard, transfers) are **not** built yet.

**Backend** — `Backend/src/main/java/co/ehealth/platform/pharmacy/stock/`:
migration `V35__pharmacy_stock_catalog.sql` (9 tables: products, facility
assortment, stock locations, batches, stock accounts, transactions,
entries, receipts, receipt lines); `PharmacyStockLedgerService.postEntries()`
is the one place quantity ever changes — pessimistic row locks acquired in
a deterministic (product, batch, location, bucket) order across every
line of a posting, idempotency keys required per posting attempt (client-
supplied, server-hashes the body to detect a reused key with different
content), non-negative balance enforced inside the same lock. Verified
directly (not just unit-tested): 3×30 receipt = 90 with correct
attribution (STK-02), idempotent retry returns the original result and a
changed body on a reused key is rejected 409 (STK-10), conflicting
expiry on the same lot is rejected (STK-06), FEFO batch ordering, and —
the one that actually proves the locking works — **10 concurrent HTTP
requests posting against the same stock account, all 10 applied with the
exact correct final balance, no lost updates.**

**Frontend** — `Frontend/src/pharmacy/`: `PharmacyLayout` (tab nav),
`products/` (list, add, detail+batches), `stock/` (balances + Receive
Stock with a client-side review step before posting), `ledger/` (movement
history with CSV export). New `shared/api/pharmacyStock.ts`.

**Deliberate Phase 1 simplifications** (each is a real, documented scope
cut, not an oversight — revisit before relying on stock-backed dispensing):
- **Permissions**: reused existing `PHRM:VIEW`/`PHRM:MANAGE` rather than
  building the plan's proposed finer `STOCK_VIEW`/`PRODUCT_MANAGE`/
  `STOCK_RECEIVE` capabilities — this codebase's permission model is a
  fixed two-tier VIEW/MANAGE by design, not per-action.
- **Receipts have no persisted draft lifecycle** — `ReceiptStatus` is
  always `POSTED`; "review before posting" is a client-side confirm step
  before one atomic API call, not a resumable server-side draft someone
  can save and reopen later.
- **One stock location per facility** — `pharmacy_stock_locations` exists
  and is schema-ready for real bin/location tracking, but Phase 1
  auto-creates exactly one ("Main") per facility; nobody manages locations
  directly yet.
- **Only the AVAILABLE bucket posts** — `StockBucket.HELD` exists in the
  enum for Phase 2's hold/release movements but nothing writes to it yet;
  "available" and "physical" are the same number today.
- **No dispensing integration** — Phase 3's job; `PrescriptionService`
  does not call `PharmacyStockLedgerService` yet, so dispensing a
  prescription still doesn't touch stock quantity at all.
- **No dashboard, expiry worklist, or stock counts** — Phase 4/2 work;
  only Stock/Products/Ledger views exist.
