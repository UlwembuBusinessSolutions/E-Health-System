# Pharmacy module — build contract (Phase 2–4)

This is the single source of truth every backend and frontend agent builds against.
It extends `pharmacy-stock-ledger-plan.md` (Phase 1 shipped: products, batches, receipts,
immutable ledger). **Design reference:** `C:\Users\ephra\Downloads\5 · Add a product-html\*.dc.html`
(open `Stock`, `Receive`, `Collect`, `Ledger`, `AddProduct`, `StockCount`, `Reorder`, `Suppliers`,
`Register`, `OpeningStock` — treat them as visual/behaviour mockups, not code to copy).

## 0. Ground rules (apply to every change)

- **Clean, human-readable code.** Small functions with one job, intention-revealing names, no dead code,
  no commented-out code, no copy-paste blocks. Comments explain *why*, not *what* (match the existing
  "why-note" style in `PharmacyStockLedgerService`). No clever one-liners.
- **Never write stock quantities outside `PharmacyStockLedgerService.postEntries()`.** Every quantity change
  is an immutable ledger entry with an idempotency key. Corrections are new entries (reversal), never edits.
- **Migrations:** additive Flyway only, in `Backend/src/main/resources/db/migration/tenant/`.
  Versions are pre-assigned below — never take another agent's number, never edit an applied migration
  (V1–V40 are applied).
- **Do NOT start the Spring app or run Flyway against the shared dev database.** Compile with
  `mvn -q -DskipTests compile`; unit-test pure logic with plain JUnit/Mockito (no DB).
  The integrator runs the full app once after merging.
- **Frontend:** React 19 + TypeScript + Tailwind 4 + TanStack Query + react-hook-form/zod.
  Reuse `Frontend/src/shared/components/*` (Card, Button, Input, Select, Switch, PageHeader, StatusPill,
  toast). Use the existing token classes (`bg-surface-raised`, `text-text-secondary`, `border-border-subtle`,
  `brand-*`, `danger-*`, `amber-*`, `success-*`). Verify with `npm run build` (tsc + vite) and `npm run lint`.
- **Responsive & accessible:** every page works from 360 px up. Tables become stacked cards below `md`.
  44 px touch targets, real `<button>/<label>/<input>`, visible focus, `aria-label` on icon buttons,
  never colour alone for status. Respect `prefers-reduced-motion`.
- **Optimised:** debounce search (250 ms), server-side pagination/filtering for lists > 50 rows,
  `staleTime` on read queries, invalidate precisely (no blanket refetch), no N+1 queries in services
  (use fetch-joins / batched `IN` lookups).
- **Errors:** use the existing exception → problem-JSON pattern in `GlobalExceptionHandler`
  (409 conflict, 422 validation, 403 permission). Messages are plain language a pharmacist can act on.
- **Permissions:** existing `PHRM:VIEW` (read) / `PHRM:MANAGE` (write). Dispensing additionally requires
  a current SAPC registration (existing `StaffService.getLicenseStatus()` check).
- **Dates:** expiry is always a full calendar day (`YYYY-MM-DD`, `ExpiryPrecision.DAY`). Display `D Mon YYYY`.
- **Money:** none in this module.

## 1. Domain additions (names are final)

### Product tracking
Existing `PharmacyProduct` keeps `batchTracked` / `expiryTracked`. Add:

| Column | Meaning |
| --- | --- |
| `serial_tracked boolean` | one ledger identity per unit (devices). Mutually exclusive with `batchTracked` |
| `schedule varchar(2) null` | `S5` or `S6` for scheduled medicines, else null |
| `cold_chain boolean` | 2–8 °C on receipt required |
| `preferred_supplier_id uuid null` | usual supplier (FK `pharmacy_suppliers`) |

Tracking presets seen in the UI: **Lot + expiry** (`batchTracked=expiryTracked=true`), **Serial number**
(`serialTracked=true`), **Quantity only** (all false). `StockBaseUnit` gains `BOX`, `KIT`.
`StockCategory` gains `DEVICE`.

### Suppliers
`pharmacy_suppliers(id, name, name_key unique, phone, email, status ACTIVE|ARCHIVED, merged_into_id null,
created_by, created_at, updated_at)`. `name_key` = lower-case, strip `pty|ltd|limited|the|and|co|cc`
and non-alphanumerics. Receipts reference `supplier_id` (keep `supplier_name` as the recorded-at-time text).

### Serials
`pharmacy_serial_units(id, product_id, batch_id null, serial_number, status IN_STOCK|REMOVED, received_entry_id,
removed_entry_id null)` unique `(product_id, serial_number)`.

### Dispensing
- `prescription_items.product_id uuid null` — the stock product this item is dispensed from
  (nullable for legacy rows). `pharmacy_drug_mappings(drug_name_key unique, product_id)` remembers a
  pharmacist's confirmed mapping so the same drug name pre-selects next time.
- `pharmacy_dispense_allocations(id, prescription_item_id, batch_id, quantity, stock_transaction_id)`.
- `prescription_items.dispensed_quantity int` (supports partial dispensing; remaining = quantity − dispensed).
- `prescription_collections(id, prescription_id, collected_by_patient boolean, collector_name, collector_id_type,
  collector_id_number, relationship, phone, authorisation_type, proof_document_ref, signature_ref, id_verified,
  notes, handed_over_by, handed_over_at)` — one per hand-over event.
- `prescription_returns(id, prescription_item_id, quantity, condition UNOPENED|DAMAGED|WRONG_ITEM, reason,
  restocked boolean, stock_transaction_id null, recorded_by, recorded_at)`.
- `prescription_substitutions(id, prescription_item_id, substitute_product_id, status REQUESTED|APPROVED|REJECTED,
  requested_by, requested_at)`.

### Counts
`pharmacy_stock_counts(id, facility_id, scope ALL|AREA|PRODUCT, scope_label, blind boolean, status DRAFT|POSTED|CANCELLED,
started_by, started_at, posted_at, reference)` and `pharmacy_stock_count_lines(id, count_id, product_id, batch_id null,
baseline_quantity, counted_quantity null, reason null, baseline_taken_at)`.
`baseline_quantity` is the system quantity **at the moment the line was counted** — later dispensing never
creates a false variance. A found lot not in the ledger is a line with `batch_id null` + `lot_number`, `expiry_date`.

### Scheduled register
`pharmacy_schedule_register_entries(id, facility_id, product_id, entry_at, rx_serial null, patient_name null,
patient_id_ref null, prescriber_name null, prescriber_reg_no null, quantity_in, quantity_out, balance_after,
dispensed_by, witnessed_by null, lot_number, kind DISPENSED|RECEIVED|DESTROYED|LOST|RETURNED|OPENING,
ledger_transaction_id null)` — append-only (no UPDATE/DELETE grants in service; DB trigger blocks update/delete).
`pharmacy_schedule_day_closes(id, facility_id, product_id, business_date, opening, dispensed, received,
expected, counted, variance, variance_reason null, closed_by, closed_at)` unique `(facility_id, product_id, business_date)`.

## 2. Migration numbers (pre-assigned)

| Version | Owner | Contents |
| --- | --- | --- |
| `V41__pharmacy_ledger_operations.sql` | B1 | ledger filter indexes, adjustment reasons, `reverses_transaction_id` usage |
| `V42__pharmacy_suppliers_and_tracking.sql` | B2 | suppliers, serial units, product columns, receipt supplier FK + flagged-line columns, enum/CHECK widening |
| `V43__pharmacy_stock_dispensing.sql` | B3 | item product mapping, allocations, collections, returns, substitutions |
| `V44__pharmacy_counts_and_register.sql` | B4 | counts, count lines, schedule register, day closes |

CHECK constraints backing enums must be widened in the same migration (see memory note: new enum values
need a matching CHECK change).

## 3. API (all under `/api/v1/pharmacy` unless noted; `facilityId` scopes every stock query)

Pagination: `?page=0&size=50` → `{items, page, size, totalItems, hasMore}` (existing `PagedResult`).
Write endpoints needing exactly-once semantics take `Idempotency-Key` (existing mechanism).

### B1 — Ledger operations & worklists
| Method + path | Purpose |
| --- | --- |
| `POST /adjustments` | `{facilityId, productId, batchId?, serialNumbers?, mode: ADD\|REMOVE, quantity, reason, note?}`. Reasons — REMOVE: `EXPIRED, DAMAGED, RECALLED, LOST_OR_STOLEN, WRONG_ENTRY, OTHER`; ADD: `FOUND_IN_COUNT, RETURNED_BY_PATIENT, RETURNED_FROM_WARD, WRONG_ENTRY, OTHER`. `OTHER` needs a note (≥3 chars). REMOVE cannot exceed lot balance. Posts `WRITE_OFF`/`ADJUSTMENT_NEGATIVE`/`ADJUSTMENT_POSITIVE`. |
| `POST /transactions/{id}/reverse` | `{reason, note?}` — linked REVERSAL; rejected (409, actionable) if the receipt's stock was already used. |
| `GET /ledger` | existing + filters: `productId, type, supplierId, patientId, q, from, to`. Each entry adds `supplierName, supplierId, patientName, patientId, prescriptionSerial, lotNumber, expiryDate, reason, reversedByTransactionId`. |
| `GET /products/{id}/history` | per-product ledger history with running balance (same entry shape). |
| `GET /stock` | existing + `?q=&status=LOW\|OUT\|EXPIRING&page=&size=`; row adds `nextExpiry, reorderThreshold, serialTracked, schedule, lotCount, archived`. |
| `GET /dashboard` | `{lowCount, outCount, expiringCount, expiredCount, awaitingCollectionCount}` |
| `GET /expiry` | lots expiring ≤ N days (`?days=90`) and expired lots with remaining quantity. |

### B2 — Suppliers, receiving, serials, reorder, opening stock
| Method + path | Purpose |
| --- | --- |
| `GET/POST /suppliers`, `PATCH /suppliers/{id}` | list (`?q=&status=`) / create / edit. Create returns 409 `{code: DUPLICATE_SUPPLIER, existing:{id,name}, similar: bool}` on exact/near name match. |
| `POST /suppliers/{id}/archive`, `/reactivate` | lifecycle |
| `POST /suppliers/{id}/merge` | `{intoSupplierId}` — re-points receipts, archives source with `merged_into_id`. |
| `GET /suppliers/{id}/receipts` | recent receipts for the expand row. |
| `GET /receipts`, `GET /receipts/{id}` | list (`?supplierId=&q=&from=&to=`) with `{id, receiptNumber, supplierId, supplierName, invoiceNumber, receivedAt, receivedByName, lineCount, totalUnits, status, usedStock}`; detail adds lines (product, lot, expiry, quantity, state ON_SHELF\|PARTLY_USED\|REVERSED, flags). |
| `POST /receipts` | existing, extended: `supplierId`, `invoiceNumber`; lines gain `serialNumbers[]`, `expiryDate` (DAY, required for expiry-tracked), `temperatureC`, `coldBoxIntact`, `flag {reason: DAMAGED\|SHORT\|WRONG_ITEM\|NEAR_EXPIRY, note, acceptedQuantity}`. Rejected quantity is not stocked. Cold-chain products outside 2–8 °C or box not intact must carry a flag. |
| `POST /receipts/{id}/reverse` | reverse the whole receipt (all lines atomically) — same rule as above. |
| `POST /products`, `PATCH /products/{id}` | extended with `serialTracked, schedule, coldChain, preferredSupplierId`. |
| `GET /reorder?supplierId=` | `{supplier, lines:[{productId,name,sub,packSize,onHand,reorderThreshold,targetQuantity,suggestedQuantity,status}]}`; suggested = round-up-to-pack(target − onHand). Includes the supplier's linked products; low/out pre-suggested. |
| `PUT /suppliers/{id}/products/{productId}` / `DELETE` | link / unlink a product to a supplier's order list. |
| `POST /opening-stock/validate` | `{facilityId, rows:[{sku,lot,expiry,quantity}]}` → per-row `{status: OK\|UNKNOWN_PRODUCT\|BAD_EXPIRY\|DUPLICATE_LOT\|BAD_QUANTITY, hint, product?}` |
| `POST /opening-stock` | posts validated rows as `OPENING_BALANCE` once per facility (409 if already loaded). |

### B3 — Dispensing integration (`/api/v1/prescriptions/...`, plus mappings)
| Method + path | Purpose |
| --- | --- |
| `GET /prescriptions/queue?facilityId=` | existing, items now carry `productId, mappedProductName, remainingQuantity, dispensedQuantity, suggestedLot {batchId, lot, expiryDate, available}, usableLots[], skippedExpiredLots[], stockStatus (IN_STOCK\|LOW\|NONE), isScheduled/schedule, substitutionStatus` |
| `GET /prescriptions/search?q=&state=ALL\|QUEUE\|OUT_OF_STOCK\|DISPENSED&facilityId=` | RX serial, patient name, patient MPI; returns summary rows incl. queue state |
| `PUT /prescriptions/{id}/items/{itemId}/product` | `{productId}` confirm/override mapping (saves `pharmacy_drug_mappings`) |
| `POST /prescriptions/{id}/items/{itemId}/dispense` | existing path, **now stock-backed**: `{quantity?, batchId?}` (default = remaining, FEFO, never an expired lot). Deducts atomically with the dispensing record, writes allocation + ledger `DISPENSE` entry carrying patient/prescription reference. Partial allowed. 409 on insufficient stock / expired lot. |
| `POST /prescriptions/{id}/collect` | `{items?: [itemId], collectedByPatient, collector?: {...}, idVerified, signature?, proof?}` — hands over every in-stock pending item atomically, records the collection, Schedule 5/6 + third party requires written authorisation (422 for verbal). |
| `POST /prescriptions/{id}/items/{itemId}/return` | `{quantity, condition, reason}` → restock (UNOPENED/WRONG_ITEM) or waste (DAMAGED) ledger entry. |
| `POST /prescriptions/{id}/items/{itemId}/substitution` | request prescriber approval (emails via existing message mechanism); `PATCH` to record approve/reject. |
| `GET /pharmacy/stock-arrivals?facilityId=` | out-of-stock items whose product now has usable stock. |
| `GET /patients/{patientId}/dispensing` | per-patient dispensing history incl. lot + expiry. |

### B4 — Counts, register
| Method + path | Purpose |
| --- | --- |
| `GET /counts?facilityId=&status=`, `POST /counts` | list (drafts + past) / start `{facilityId, scope, areaLabel?, productQuery?, blind}` |
| `GET /counts/{id}` | lines with `baselineQuantity` hidden while `blind && status=DRAFT` |
| `PUT /counts/{id}/lines/{lineId}` | `{countedQuantity}` — records baseline = current system quantity at that moment |
| `POST /counts/{id}/found-lots` | `{productId, lotNumber, expiryDate, quantity}` |
| `PUT /counts/{id}/lines/{lineId}/reason` | `{reason}` |
| `POST /counts/{id}/post` | requires a reason on every variance line; posts one `ADJUSTMENT_*` transaction per variance (baseline-relative); uncounted lines untouched; idempotent. |
| `POST /counts/{id}/cancel` | discard draft |
| `GET /schedule-register?facilityId=&productId=` | entries (append-only) + running balance |
| `POST /schedule-register/entries` | `{productId, kind, quantity, rxSerial?, patientName?, prescriber?, lotNumber, witnessStaffId?, witnessPin?}` — S6 requires a witness distinct from the actor |
| `GET /schedule-register/day-close?facilityId=&productId=&date=` , `POST` | reconciliation card / sign-and-close (variance needs a reason ≥5 chars) |

Dispensing a Schedule 5/6 item automatically appends a register entry (inside the dispensing transaction).

## 4. Frontend structure

```
Frontend/src/pharmacy/
  components/        shared primitives (F0): SearchInput, StatusPill-variants, Modal, Drawer, ConfirmDialog,
                     QuantityInput, ReasonPicker, ExpiryText, StockStatusPill, EmptyState, ResponsiveTable
  lib/               format.ts (dates D Mon YYYY, units), units.ts, debounce hook, usePagedSearch
  stock/             StockPage + parts, AdjustStockDialog, EditProductDialog, ProductHistoryTab
  products/          AddProductPage (presets + copy), (existing list/detail kept or merged into stock)
  receiving/         ReceiveStockPage, SupplierPicker, AddProductPanel, FlagLineControl
  suppliers/         SuppliersPage, MergeSuppliersDialog, SupplierDialog
  reorder/           ReorderPage, PurchaseOrderView
  ledger/            LedgerPage (Movements | Receipts tabs), ReverseDialog
  counts/            StockCountPage (3 steps), CountDrafts
  register/          ScheduleRegisterPage
  opening-stock/     OpeningStockPage
  import/            ImportPage (choose file, match columns, check rows, done + undo)
  dispensing/        DispensingQueuePage, PrescriptionCard, ItemRow, CollectionDrawer, SearchPanel
  PharmacyLayout.tsx  tab nav: Dispensing | Stock | Receive | Reorder | Ledger (+ "More": Count, Suppliers, Register)
Frontend/src/shared/api/
  pharmacy.ts            (prescriptions — B3/F3)
  pharmacyStock.ts       (stock, products, ledger — F1)
  pharmacyReceiving.ts   (receipts, suppliers, reorder, opening stock — F2)
  pharmacyCounts.ts      (counts, register — F4)
```
Routes (added to `app/router.tsx` by the integrator): `/app/pharmacy` (dispensing), `/stock`, `/products/new`,
`/receive`, `/suppliers`, `/reorder`, `/ledger`, `/counts`, `/register`, `/opening-stock`, `/import`.

## 5. Acceptance (must hold after integration)

Receive 3 packs × 30 → exactly 90; retry with same key → no second movement; remove with reason writes one
negative entry and the lot balance matches; reverse an unused receipt works, a used one is refused with a clear
message; dispensing deducts from the oldest non-expired lot and never goes negative; partial dispense leaves the
remainder pending; Schedule 6 dispense without a witness is refused; stock-count variance ignores movements made
after the line was counted; two users can't dispense the last unit twice; wrong-facility/tenant reads are denied;
UI works at 390 px and 1280 px.

## CSV import (products and stock)

`/api/v1/pharmacy/import`, all PHRM:MANAGE. Migrations V46 (import batches) and V47 (register kind REVERSED).

| Call | What it does |
|---|---|
| `POST /import/check` | `{supplierId?, invoiceNumber?, rows:[{sku,name,category,unit,packSize,schedule,lot,expiry,quantity,supplier,invoice,confirmNewProduct}]}` → per-row `{status: RESTOCK\|NEW_PRODUCT\|PROBLEM, problem, hint, suggestion, warning, ...}` plus a summary. Saves nothing. Max 2000 rows. |
| `POST /import` | Same body plus `facilityId`, `fileName`. Refused (422) while any row is a problem. In one transaction: creates the missing products, then one receipt per supplier/invoice group through the normal receiving service. |
| `POST /import/{id}/undo` | Reverses the import's receipts and archives the products it created. 409 if already undone, past 24 hours, or if any imported stock has been used (nothing changes). |
| `GET /import/recent?facilityId=` | Last 20 imports with `canUndo`. |

Rules: a row with no quantity creates the product only (medicines default to lot and expiry tracking); a known SKU
with no quantity is flagged. A look-alike SKU (typo distance 2 or containment) is held back until the user picks the
existing SKU or confirms it is new. Serial-tracked, cold-chain and archived products are sent to Receive stock.
Suppliers are matched by the same name key as the Suppliers page and never created by an import. A cancelled
receipt (including an undone import) writes a REVERSED entry to the scheduled register so its balance stays true.

## Prescribing from stock (migration V48)

| Call | What it does |
|---|---|
| `GET /api/v1/prescribing/medicines?q=` (PHRM:VIEW) | Searches the pharmacy's products (min 2 characters). Each result: `available` (usable lots only, expired excluded), `level` IN_STOCK / LOW (at or under reorder level) / OUT, `nearestExpiry`, and for OUT products in-stock `alternatives` with the same generic name. Also returns which pharmacy prescriptions go to. |
| Sign / amend consultation, `POST /prescriptions` | Items may carry `productId` (picked from the list) and the request may carry `purchaseItems` (medicines the patient buys). |

Rules enforced on the server inside the sign transaction: lines with a `productId` may not ask for more than the
shelf holds (lines of one product add up); a `purchaseItems` line for a product the shelf could still cover, after the
dispensed lines, is refused; the reason (OUT_OF_STOCK, SHORT_STOCK, NOT_STOCKED) is decided by the server, never the
client. A picked product arrives at the pharmacist already matched (mapping CONFIRMED). Buy lines live in
`prescription_purchase_items`, apart from `prescription_items`, so dispensing, partial dispensing and the queue never
see them; a prescription with only buy lines is complete at once. They appear on the pharmacy screens and on the
printed prescription under "To buy at a pharmacy".

## Only the prescriber chooses the medicine (migration V49)

The pharmacist can no longer match a typed drug name to a stock product. `PUT /prescriptions/{id}/items/{itemId}/product`,
the remembered-name suggestions (`pharmacy_drug_mappings`) and the picker on the dispensing screen are removed.
A line is either CONFIRMED (the prescriber picked the product when writing the prescription) or UNMAPPED (an older
free-text line). An UNMAPPED line cannot be dispensed (422 naming the prescriber); the pharmacist uses "Message prescriber"
to ask for a correction. What the pharmacist still decides is how much of the prescribed medicine to hand over now
(partial dispensing) and which usable lot, first-expiring by default; a substitute still needs the prescriber's approval.


## Starting a consultation without vitals (migration V50)

`POST /visits/{visitId}/consultations` takes an optional body `{vitalsBypassReason: EMERGENCY | FOLLOW_UP_NO_CHANGE | OTHER, vitalsBypassNote}`.
A visit with an active vitals assessment starts as before. A visit without one is refused (400) unless a reason is given;
OTHER also needs a note of at least 3 characters. The reason and note are saved on the consultation (and returned as
`vitalsBypassReason` / `vitalsBypassNote`), written to the `CONSULTATION_DRAFT_CREATED` audit entry, and kept even if vitals are
taken later. Asking again for the same visit returns the existing draft with its original reason.

## Structured prescription entry and saved draft (migration V51)

A prescription line carries its directions as separate fields: `directions {strengthForm, dose, route, frequency, duration,
quantityUnit, instructions}` on both pharmacy lines and buy lines, in addition to `dosage`, the readable sentence the
pharmacy screens and the printout show (now up to 300 characters). Both are returned in the prescription views.

The doctor's unsigned prescription is saved with the draft consultation: `PATCH /consultations/{id}` accepts
`prescriptionDraft` (JSON text, up to 100 000 characters), `GET .../consultations/current` returns it, an omitted field leaves
what is saved untouched and an empty string clears it. The consultation screen autosaves notes and prescription together
shortly after the last change, so closing the record or switching device loses nothing.


## Diagnosis catalogue (migration V52)

- `diagnoses` holds one row per condition: ICD-10 entries seeded by the migration (`source = ICD10`, with a `code`) and entries a clinician added by typing a name (`source = CUSTOM`, no code). `name_key` (lower case, spaces collapsed) is unique, so the same name typed twice is one entry.
- `GET /api/v1/diagnoses?q=` (RECQ:VIEW) searches by name or code as the doctor types: at least 2 characters, at most 15 results, exact code first. `%`, `_` and `\` in the text are not wildcards.
- A consultation diagnosis is added with either `diagnosisId` (picked) or `diagnosisText` (typed). A typed name that is not in the catalogue is added to it as CUSTOM; one that is reuses the existing entry. `consultation_diagnoses.diagnosis_id` links each recorded diagnosis to its entry, and `code`/`coding_system` are copied from it. The same applies to `diagnoses` on amend.
- `GET /api/v1/diagnoses/summary?from&to` (default last 30 days) counts how often each diagnosis was recorded on consultations signed in the period, most frequent first. This is the base for later analysis.
- Existing free-text diagnoses were turned into CUSTOM entries and linked by the migration.

## Carrying on after a transfer (migration V53)

- A transfer creates a new visit that points back at the visit it replaced (`transferred_from_visit_id`). `GET /api/v1/visits/{visitId}/consultations/continuable` follows those links (up to 10 visits back) and returns the nearest earlier **signed** consultation of the episode: where and when it was signed, who signed it, the outcome, its diagnoses, and `vitalsVisitId` (the nearest visit in the chain, this one first, with vitals). `item` is null when this visit already has a consultation or nothing earlier was signed.
- `POST /api/v1/visits/{visitId}/consultations` accepts `continueFromConsultationId`. The id must be the one `continuable` offers for that visit, otherwise 400. The new draft gets a copy of the history, medications, allergies, examination, investigations and treatment plan, and of the diagnoses (with their catalogue links). The prescription is not copied. If any visit in the chain has vitals, no vitals-bypass reason is needed. The earlier consultation is not changed.
- `consultations.continued_from_consultation_id` records the link; consultation responses carry it as `continuedFrom` (same shape as the `continuable` item).
- The diagnosis summary counts a diagnosis once per episode: a diagnosis a continued consultation inherited from the one it continues is not counted again.
- Choosing "Start a new problem" in the screen is the ordinary start (vitals bypass rules apply).

## All of a patient's consultations

- `GET /api/v1/patients/{patientId}/consultations` (RECQ:VIEW) lists the patient's consultations across every visit, newest first, at most 100: those in progress (DRAFT) and signed ones. An amended consultation appears once, as its latest version (`supersedesConsultationId` is set); the earlier versions stay in that visit's own history. Each item is `{ consultation, visitDateTime, facilityName }`, the consultation in the same shape as everywhere else, diagnoses included.
- The Consultation tab shows this list under the current consultation, searchable by diagnosis name or code. It also works with no visit open. **Open** shows a signed consultation from another visit (with Amend); **Continue editing** opens a draft. Nothing is edited in the list itself: editing happens in the same draft and amend screens as for the current visit.

## Consultations in progress

- `GET /api/v1/consultations/in-progress` (RECQ:VIEW) lists the signed-in clinician's own unsigned consultations, most recently saved first, at most 50: consultation, visit, patient (name, MPI), facility and when it was saved. Someone who has started none gets an empty list.
- The Dashboard and the Patients page show them as "Consultations in progress", each linking to `/app/patients/{patientId}?visitId={visitId}&tab=consultation`, which opens the patient straight onto that consultation. The panel is hidden when the list is empty or cannot be read.
