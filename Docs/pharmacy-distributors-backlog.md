# Pharmacy › Distributors — what is still missing

Suppliers (V81), Demanders (V82) and the hardening pass (V83) replicate the
City of Tshwane preprod screens: Supplier/Create, Supplier list/view/edit,
Demanders list, DemanderAdd/View/Edit, and Settings › Accounts & Cost
Centres. They were compared field by field against records created on
Tshwane preprod on 2026-11-19 (supplier 496 "ULWEMBU TEST Supplier - please
delete", demander 115 "ULWEMBU TEST Ward - please delete", Karen Park
Clinic — still there).

This file lists what is **not** built yet, grouped by what it waits for.
Update it as items are done. Requisitions and Ordering & Receiving are
planned in `pharmacy-requisitions-ordering-plan.md`.

## Waits for Requisitions (Tshwane: Ordering and Receiving › Requisition)

| Missing | What it needs from Requisitions |
|---|---|
| Demander **Issues** tab (requisition no., created, items, cost, date issued, voucher no., status; date filter) | Requisitions issued to the demander. The tab shows an empty state for now. |
| Use of a demander's **authorised items** | "Restrict to authorised items only" limits what a requisition may contain. |
| Use of the demander's own **min / max** and **Use max** | A requisition suggests quantities that top stock up to max. |
| **Requisition settings**: allow urgent, require pharmacist authorisation, frequency and day, max requisition value (amounts above need DD authorisation) | Rules applied when a requisition is raised, approved and posted. Stored on the demander today, not enforced. |
| **Demander-to-demander transfers** | A transfer between units is a requisition between demanders. |
| **Suggested min / max from the demander's own use** | Tshwane: average daily consumption = issued to the demander over 30 days ÷ 30. Today it uses the whole clinic's dispensing. |
| Account **Usage** and **Remaining** columns (Tshwane's account list) | What requisitions charged to each cost centre this financial year. |

## Waits for Ordering & Receiving (Tshwane: Purchase Order, Receive Order / GRN)

Tshwane's purchase orders have a workflow (Draft → Posted → Approved /
Declined), a voucher number and an account (cost centre); deliveries are
GRNs against a store with a GRN number and status (Partial, Received,
Completed, Pending items). Our purchase orders are a simple record and
receipts are not linked to them.

| Missing | Notes |
|---|---|
| Supplier list **Open PO / Completed PO** columns | Needs receipts (GRNs) linked to purchase orders. The list shows the total number of orders. |
| PO / GRN status on the supplier's **Transactions** tab | Same. |
| PO account (cost centre), voucher number, approval | Part of Tshwane's Purchase Order screens. |

Already working without it (checked 2026-11-20): a supplier's linked
products appear on its Reorder sheet (only those the clinic stocks), a
purchase order raised from the sheet shows on the supplier's Transactions
tab with items and cost, and an inactive supplier cannot be ordered from.

## Waits for another module

| Missing | Module |
|---|---|
| **IP ranges** choosing the demander when a doctor signs in | Where a doctor uses stock: Consultation Room Stock / dispensing. The ranges are stored and validated. |
| **Room stock** (procedure-linked deductions) | Tshwane's Consultation Room Stock and procedure recording. |

## Decisions still open

- Delete: suppliers, demanders and cost centre accounts are made inactive /
  switched off instead of deleted, so history stays. Tshwane deletes.
- Receiving / reorder supplier pickers list every active supplier, ranking the
  clinic's own (and its default) first. Tshwane may show only the clinic's
  suppliers.
- Linked products on the supplier Edit page save immediately; Tshwane's Edit
  page queues them as "pending changes" until Save.
- Tshwane asks for a demander's bed count twice (Basic info and Staff &
  settings); ours asks once.

## Done in the hardening pass (2026-11-20, V83)

- A save made over someone else's change is refused (suppliers, demanders),
  with a notice and "Reload their version".
- Unsaved changes: following any in-app link asks first (catalogue, supplier
  and demander editors share one guard).
- Settings › Accounts & Cost Centres (Pharmacy › More › Accounts & cost
  centres): per-clinic "requires a cost centre" switch (on by default, as on
  Tshwane), account list with clinic filter, add / edit / switch off, account
  description.

## Deployment

V81–V83 need a server update package (see `deploy/`) built from the
committed code when the release is ready.
