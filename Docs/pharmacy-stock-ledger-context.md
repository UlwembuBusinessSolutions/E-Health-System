# Pharmacy stock ledger — compact context and handoff

Updated: 2026-09-17 (Phase 1 implemented same day — see plan doc's own
"Phase 1 implementation notes" section for what shipped and what's
deliberately deferred)  
Full scope: [Pharmacy stock-ledger plan](pharmacy-stock-ledger-plan.md)

## Task in one paragraph

Phase 1 is real and running: product catalog, batch/expiry tracking,
receiving, and an immutable stock ledger with idempotent, concurrency-safe
posting (verified under real concurrent load). Not yet built: dispensing
integration (Phase 3), holds/adjustments/counts (Phase 2), dashboard/
expiry-worklist/exports beyond stock-balances+batch-expiry CSVs (Phase 4),
transfers (Phase 5).

## Application map

| Area | Existing location / contract |
| --- | --- |
| Active frontend | `Frontend/` — React, TypeScript, Vite, React Query |
| Main routes | `Frontend/src/app/router.tsx` |
| Staff navigation | `Frontend/src/app/components/Sidebar.tsx` |
| Dispensing screen | `Frontend/src/pharmacy/PharmacyQueuePage.tsx`; `/app/pharmacy` |
| Prescription API/types | `Frontend/src/shared/api/pharmacy.ts` |
| Print view | `Frontend/src/pharmacy/PrescriptionPrintPage.tsx` |
| Backend pharmacy | `Backend/src/main/java/co/ehealth/platform/pharmacy/` |
| Core integration point | `PrescriptionService.java` — item and bulk dispensing |
| Facilities | `Backend/src/main/java/co/ehealth/platform/facility/` |
| Authorization | `identity/PermissionService.java`, `identity/StaffService.java` under backend package root |
| Audit | `core/audit/AuditLogService.java` under backend package root |
| Module | `core/tenant/ModuleCode.java`: `PHRM`; currently VIEW/MANAGE permissions |
| Database | PostgreSQL, tenant schemas, `Backend/src/main/resources/db/migration/tenant/` |
| Tests | `Backend/src/test/`; `Frontend/tests/` browser smoke scripts |
| Other frontend tree | `fr/` exists; not the active target of this plan |

## Confirmed baseline

- Prescription items have free-text drug/dosage and integer quantity; no stock catalog/batch deduction in the reviewed dispensing service.
- Dispensing is item-based. OUT_OF_STOCK items can later be dispensed.
- PARTIALLY_DISPENSED is a prescription rollup across items, not within-item partial quantity supply.
- Facilities include CLINIC, HOSPITAL, STORE and PHARMACY.
- Prescription facility comes from its visit; add explicit authorized stock-dispensing location rather than assuming they match.
- No existing product/batch/stock ledger was found. Recheck workspace changes before coding.

## Non-negotiable stock rules

1. Create product != receive stock. Creator and receiver are separate actor fields, derived server-side.
2. Posted movements cannot be edited/deleted. Correct with checked reversal/replacement entries.
3. Archive products; dispose/write off stock through movements. Do not delete history.
4. Track integer base units initially. Persist pack conversion; do not infer units from dosage text.
5. Available excludes expired/held/recalled stock. Physical includes it until removal. Never double-count overlapping block reasons.
6. Expiry is per lot; check it inside dispensing, regardless of reminder job health. FEFO applies only to eligible lots.
7. Lock/recheck balances; prohibit negative stock; atomically commit stock, dispensing and audit.
8. Posting commands require idempotency. Two concurrent users cannot dispense the same last units.
9. Legacy prescription items require explicit reviewed mapping; no automatic medicine substitution.
10. Receipt replenishment does not auto-dispense a prescription. Shortage labels are separate from inventory balances.
11. Facility and tenant authorization apply to lists, details, metrics and exports.
12. No silent CSV truncation, mixed-unit totals or fabricated historical deductions.

## New files/areas proposed

```text
Frontend/src/pharmacy/
  PharmacyLayout.tsx
  PharmacyDashboardPage.tsx
  products/ stock/ ledger/ expiry/ counts/ transfers/
Frontend/src/shared/api/pharmacyStock.ts
Backend/src/main/java/co/ehealth/platform/pharmacy/stock/
  product/ batch/ ledger/ receipt/ count/ reporting/ transfer/
Backend/src/main/resources/db/migration/tenant/<next additive versions>
```

New tables: products, facility assortment, stock locations, batches, stock accounts, transactions/entries, receipts/lines, dispense allocations, counts/lines; transfers and export jobs later. All use tenant storage. Do not edit applied migrations or preassign a version without inspecting current files.

## Delivery order

0. Confirm units, expiry policy, authorized locations, capabilities and cutover.
1. Product catalog + batches + receiving/opening balances.
2. Ledger integrity + holds/write-offs/adjustments + stock counts.
3. Atomic prescription-item stock deduction and explicit mappings.
4. Overview, full-dataset filters, expiry worklist and CSV reports.
5. Transfers and approved enhancements.

Preserve `/app/pharmacy` for the current queue. Add `/app/pharmacy/overview`, `/stock`, `/products`, `/ledger`, `/expiry`, `/counts`; `/transfers` later. Full plan sections 11–16 describe layouts, filters, exports, schema and API contracts.

## Open decisions

Confirm approval roles; dispensing versus stock location; product units and liquids; month-only expiry/minimum remaining shelf life; legacy mapping reviewer; opening-count/cutover owner; export limits/retention; supplier scope. Proposed first release has no reservations, automatic purchases, within-item partial quantities, valuation or cross-tenant transfers.

## Validation to retain after context compaction

Full plan section 18 lists STK-01 through STK-24. Priority checks: 3 x 30 receipt = 90; held/expired quantity excluded correctly; concurrent last-stock dispense; retry idempotency; all-or-nothing bulk posting; rollback on audit/stock failure; stale count; safe reversal; cross-tenant/facility denial; complete safe export; migration without fabricated history.

Of these, STK-01/02/05/06/10 are directly verified against the running
Phase 1 implementation, plus a 10-concurrent-request locking test beyond
what the checklist itself specifies. STK-03/04/07/08/09/11-24 either need
Phase 2/3 features that don't exist yet (holds, dispensing, counts,
transfers, exports beyond the two CSVs built) or still need a real pass —
see the plan document's own "Phase 1 implementation notes" section for the
exact list of what shipped and what's deliberately deferred.

Next implementation action: Phase 2 (immutable-ledger accuracy — holds,
write-offs, adjustments, stock counts, reconciliation) or Phase 3
(explicit product mapping + atomic batch-allocated dispensing), per the
plan's own delivery-phase gates (section 17). Read the plan document's
"Phase 1 implementation notes" section first — it names every
simplification a follow-on phase needs to either accept or revisit.
