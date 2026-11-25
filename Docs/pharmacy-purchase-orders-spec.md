# Purchase Orders: Tshwane study and build spec

Pharmacy › Ordering and Receiving › **Purchase Order**. This document records how Tshwane's purchase orders work (tested end to end on preprod, 24 November 2026), the defects we will not copy, and what we will build. Receiving against an order (GRN) is the next phase and is only outlined here.

## 1. What was tested on Tshwane preprod

All at **Karen Park Clinic** (clinic 29), signed in as Amo Admin, using the test supplier "ULWEMBU TEST Supplier – please delete" (UTS9017) and account APOLLO PHARMACY 112233.

| Order | What was done | Result |
|---|---|---|
| **NDS ORD/26 11 0112** (id 112) | Regional Depot. 3 products added, 1 removed. 10 packs of Dolutegravir/Abacavir/Lamivudine (R 183.75) and 6 packs of Abacavir/Lamivudine 600 (R 130.33), post cost R 25.50, voucher ULWPOTEST2. Saved as draft, approved at 8 + 6 packs, then posted. | **Posted**, GRN **Pending**. Total R 2,277.48. Not received: no stock was added. |
| **NDS ORD/26 11 0113** (id 113) | Buy Out. 2 packs of Abacavir/Lamivudine 600, voucher ULWPOTEST3. Edited to 3 packs, then rejected with the reason "ULW test: rejected to map the Tshwane reject flow". | **Declined**, reason shown on the order. |

Both orders are clearly marked as test data. Delete them only if the City asks. The earlier test order NDS ORD/26 11 0110 (20 November) was received in full through two GRNs.

## 2. How Tshwane's purchase orders work

### 2.1 The list page (Pharmacy/purchase_orders)

- **Filters:** From and To dates (default: the last month), Status (Show All, Draft, Posted, Approved, Declined, GRN Pending PO) and Clinic. Searching needs a clinic.
- **Clinic list:** admins see all 24 Tshwane clinics. Clinic staff are fixed to their own clinic.
- **Status cards with counts:** All, Draft, Approved, Posted, Declined, Returned and GRN Pending. Karen Park: 108 orders (7 Draft, 1 Approved, 35 Posted, 5 Declined; the rest Received or legacy).
- **Columns:** tick box, Order Ref. (opens the order), Type, Voucher No, Supplier, Account, Items, Cost, Created Date, Date Posted, PO Status, GRN Status, Print.
- **Toolbar:** Add Order, Re-Order, Change Default Supplier, Unposted List, Posted List.
- **Separate lists:** the Unposted and Posted lists are the same table, pre-filtered.
- **Leftover logistics:** "Calculate Route Plan" and "Stock to deliver" forms (driver, vehicle, delivery date, priority). These are unrelated to ordering.
- **Data source:** `POST Pharmacy/porderList/` (request 1) returns the rows plus the counts per status.

### 2.2 Adding an order (Pharmacy/add_purchase_orders)

**Order info**
- Order number (NDS ORD/YY MM NNNN), shown when the page opens.
- Items (count).
- Voucher number: optional on a draft, checked for duplicates as you type ("✔ Voucher available" or "❌ Voucher already exists").
- Expected date (defaults to today).

**Details**
- Clinic. Choosing it loads that clinic's suppliers (the default supplier is preselected if one is set), its accounts and its account requirement.
- Supplier name and code: two linked dropdowns.
- Account number and name, linked. Required only when the clinic is set to "Requires Cost Center / Account"; otherwise it shows "(not used by this clinic)".
- Order by (the signed-in user).
- Order type: Regional Depot, DDV or Buy Out.

**Summary and financial profile**
- Summary cards: line items, total quantity ordered, order value.
- Financial profile: date, total amount, "Pot Cost" (a free-text extra charge) and final total.

**Product tools**
- **Apply All:** sets every line to its suggested quantity.
- **Auto-Generate (Low Stock):** adds every product below its level.
- **Previous Purchase Order:** copies the lines of the last order.
- **Add Medicine:** the product picker window.
- **Clear All.**
- **Filters:** search, Group 1, Group 2, ATC and Contract.

**Product picker**
- Lists the whole catalogue (536 products) with ATC, ECN, ICN, description, cost price and group.
- Ticking a product adds it to the order **immediately**, on the server. SAVE only closes the window.

**Order lines**
- Columns: ATC, ICN, ECN, description, suggested quantity (with an Apply button), requested quantity (packs, digits only, at most 5), cost per pack, line total and Group 1.
- New lines start at **100 packs**.
- **Suggested quantity** = the clinic's maximum level − stock on hand.
- **Limit:** a quantity above the product's maximum shows "Limit Exceeded" and drops the line from the order.

**Saving:** only "Save as Draft" exists. It needs a clinic, order type, supplier, the account (if the clinic requires one), at least one product, at least one ticked line, and a voucher that isn't already used. On success: "Purchase Order Draft Successfully", then back to the list.

### 2.3 Viewing and approving (Pharmacy/view_order/{id}, "Order Fulfillment")

- **Header:** clinic, order type, status, voucher, supplier and code, order number and date, ordered by, expected delivery date and GRN status. Once approved it also shows the approve date and approver.
- **Lines:** medicine, min, max, cost per pack, requested quantity, **approve quantity** (editable), amount and a tick box. A selection summary shows items, quantity and amount.
- **Approve PO:**
  - Needs at least one ticked line and a voucher. The voucher becomes mandatory here and must be unique.
  - An approve quantity above the maximum shows "Limit Exceeded" and disables the button.
  - Approved quantities can be lower than requested; the order keeps both.
  - Result: **Approved**, with the approver and time recorded.
- **Reject PO:** asks for a reason. Result: **Declined**, with the reason shown on the order.
- **Post** (shown once Approved). Result: **Posted**, with the poster and time recorded. GRN status stays Pending until stock is received.
- **Edit** (drafts only, Pharmacy/edit_purchase_orders/{id}): the same form as Add, saved with "Update this Order". An order edit history is stored (`get_order_edit_history`), but no screen shows it.
- **Print** (Pharmacy/print_order/{id}), a PDF:
  - Header: clinic name, clinic code, address, email and phone.
  - Order details: type, status, voucher, supplier, number, order date, ordered by, approved by and date, posted by and date, expected delivery and GRN status.
  - Lines: min, max, cost per pack, requested quantity, approved quantity and amount.
  - Totals: Total Amount, Charges, Total Value.
  - Signature lines: Approved By, Posted By, Received By.

### 2.4 Statuses

| | Values |
|---|---|
| PO status | Draft → Approved → Posted. Draft → Declined. Legacy, no longer created: Requested, Authorised, Incomplete Order, Returned. |
| GRN status | Pending → Partial → Received → Completed (Completed means the GRN is posted and stock added). |

### 2.5 Other

- **Auto Order** on the list page (`Stock/auto_order`): previews suggested medicines with an explanation of its rules, then creates an order. It is for clinic staff only ("Auto order is available for staff users only"), so it couldn't be previewed with the admin login.
- **Reports:** PO Report, PO Summary by Supplier, GRN Summary, GRN Item and GRN Variance.
- **Audit:** every button press writes to the audit trail first (`Patient/auditlog`).

### 2.6 Who approves

- Tshwane has no separate approver role. Access is menu-based (System Settings › Assign Menu). Of its 57 roles, only **Area Pharmacist** has the Ordering and Receiving menus (Purchase Order, Receive Order, Requisition); admin accounts see every menu.
- Whoever has the menu raises, approves and posts. The person who raised an order can approve their own.
- The per-clinic "Order Authorised By" list (`getclinic_order_authorisedby`) is empty for Karen Park, and its field is hidden on the page.
- No "waiting for approval" email appears anywhere. Saving shows only the browser alert "Purchase Order Draft Successfully".

## 3. Tshwane defects we will not copy

1. **Products with no maximum level can't be ordered once you change the quantity.** The limit check returns nothing, so even 5 packs shows "Limit Exceeded". The line then stays greyed out, even after Apply All.
2. **New lines start at 100 packs** whatever the need. One draft (0085) holds 505 lines worth R 4.5 million.
3. **Suggested quantity ignores stock already on order**, which invites double orders.
4. **Double-submit creates duplicate orders:** 0082 and 0083 were created in the same second with the same voucher.
5. **The order number is shown before saving.** Two people adding orders at once see the same number.
6. **Totals disagree:**
   - The View page after approval leaves out the charges (R 2,251.98); the list and print include them (R 2,277.48).
   - The note "Amount = Request Qty × Per Pack Cost" is wrong: it uses the approved quantity.
7. **Total quantity on the Add page** multiplies the pack size twice.
8. **No separation of duties:** the person who raised an order can approve and post it. The "Authorised By" field is commented out.
9. **"Delete" on the list posts to the medicine catalogue's delete endpoint** (`Pharmacy/medList`, request 2). This was not tested, because it may delete catalogue products.
10. **Re-Order does nothing:** it asks you to tick one order, then stops.
11. **After rejecting**, you're sent to an old stock list page (`stock/list_stock`).
12. **The Min column shows the maximum value.**
13. **Data quality:** pack size 28 on a product described as "30 Tablet"; legacy orders dated 01-01-1970.
14. **Ticking a product in the picker saves it straight away**, and the lines live in a server session. Closing the tab leaves a half-built order behind.

## 4. Which clinics to show

Tshwane is a single organisation, so its admins see all 24 of its clinics. In our system each organisation (tenant) has its own database schema. **A user can never see, choose or order for another organisation's clinics.** That is enforced by tenant isolation, not by the screen. The clinic list always comes from the organisation's own facilities in Settings; it is never a fixed list.

Within an organisation:

- **The picker lists only facilities that can hold stock** (clinics, hospitals, stores and pharmacies).
- **Ordinary staff** see only the facilities they're assigned to (their home facility plus any additional ones), like Tshwane's clinic staff.
- **Organisation admins** can choose any of the organisation's facilities, like Tshwane's admins. Facility managers, like other staff, see the clinics they're assigned to, so access stays as narrow as possible.
- **The picker opens on the user's own clinic** (the `home` flag added on 24 November).
- **The server checks the facility on every save.** Hiding it on screen is not enough.

## 5. What we will build

### 5.1 Statuses: two separate columns, as Tshwane shows them

- **Order status:** Draft → Awaiting approval → Approved → Posted. Awaiting approval → Declined. Draft or Awaiting approval → Cancelled (instead of deleting, so nothing disappears from the history).
- **Sending for approval** is its own step, so a draft can be saved half-finished. Sending emails the approvers.
- **Delivery status** (filled in by the GRN phase): Awaiting delivery → Part received → Received, or Closed short.

### 5.2 Rules

| Rule | Ours |
|---|---|
| Number | `PO-000123` from a database sequence, assigned when the order is saved (no clashes). It is printed on the order. |
| Voucher | Optional on a draft. Required to approve. Unique in the organisation (case-insensitive), enforced by the database as well as the screen. |
| Supplier | Active suppliers of that clinic, with the clinic's default preselected. Inactive suppliers can't be chosen. |
| Account | That clinic's active accounts, required only if the clinic requires one (the existing setting). |
| Quantities | Ordered in packs; units = packs × pack size. Whole numbers of at least 1. |
| New line quantity | The suggested quantity, or 1 if nothing is suggested. Never 100. |
| Suggested quantity | Maximum − (on hand + already on open orders), rounded up to whole packs, never below 0. Blank when no maximum is set. |
| Above the maximum | See decision 2 and rules 15–16: by a whole pack or more, and the reason is needed to send for approval. Products with no maximum can always be ordered. |
| Cost | Pack cost copied from the catalogue onto the line, so later price changes don't alter the order. |
| Charges | Optional "Delivery and other charges", included in the total everywhere (list, order, print, email). |
| Approval | Needs PHRM:MANAGE. Approved quantity per line can be lower than ordered, or 0 to drop the line. See decision 3. |
| Post | Only for Approved orders. Records who and when. Optionally emails the supplier the order (off by default). |
| Edit | Drafts only. Each save is recorded in the order's history. |
| Safety | Optimistic locking (a stale page gets "someone else changed this order"), and an idempotency key on create, so a double click makes one order. |
| Audit | Every save, approval, decline, post, cancel and print is written to the audit log. |

### 5.3 Screens (eHealth style, light and dark mode, phone layout)

**1. Purchase orders home**
- **Status cards with counts** (All, Draft, Approved, Posted, Awaiting delivery, Declined). Clicking a card filters the list.
- **Filter bar:** clinic (scoped as in section 4), supplier, order type, status, date range with presets (Today, Last 7 days, This month, Custom), and search by PO number, voucher or supplier.
- **Table:** PO number, supplier, type, voucher, account, lines, value, created, posted, order status and delivery status pills, plus Open and Print actions.
- **Footer:** paging and Export CSV.
- **Empty states and loading skeletons.**
- The filters live in the address bar, so a filtered view can be bookmarked.

**2. New / edit purchase order**
- **Order section:** clinic, order type (three options), supplier with its code, account when required, expected delivery date, voucher (live duplicate check) and notes.
- **Products:** "Add products" opens a searchable picker. It filters by Group 1, Group 2, ATC, Contract, "linked to this supplier" and "below minimum", and adds the chosen products in one go.
- **Shortcuts:** "Add everything below minimum", "Copy the last order to this supplier", and "Fill suggested quantities".
- **Line table:** product (name, ICN, pack), on hand, on order, min/max, suggested, packs ordered, units, pack cost, line value, remove. A warning appears beside a quantity above the maximum.
- **Summary (sticky):** lines, units, subtotal, charges and total, with **Save draft**.
- **Unsaved-changes guard:** nothing is saved until you click Save. No half-built orders are left on the server.

**3. Purchase order detail**
- **Header:** number, status pills, supplier, clinic, type, voucher, account and dates.
- **History timeline:** created, edited, approved, posted, declined, with who and when.
- **Lines:** ordered and approved packs, units and values.
- **Actions by status:**
  - Draft: Edit, Approve, Decline (reason required), Cancel.
  - Approved: Post (option to email the supplier).
  - Posted: Print, and later Receive.
- **Approval panel:** voucher, and approved packs per line with live totals.

**4. Print / PDF**
- Clinic letterhead with logo, address and contact details.
- Order details and lines.
- Totals including charges.
- Signature blocks for approved by, posted by and received by.

### 5.4 Data and API (migration V86)

- **`pharmacy_purchase_orders` gains:**
  - status, delivery_status, order_type;
  - voucher_number (unique, case-insensitive, when set);
  - cost_centre_id, charges, notes;
  - approved / posted / declined / cancelled by-name-at, and decline / cancel reasons;
  - request_id (idempotency), version, updated_at.
- **Existing orders** (made from the Reorder sheet) become Draft. See decision 5.
- **`pharmacy_purchase_order_lines` gains:** line_no, pack_cost, approved_packs, and received_units (used by GRN).
- **New `pharmacy_purchase_order_events`:** the history timeline.
- **Endpoints, under `/api/v1/pharmacy/purchase-orders`:**
  - List with filters and counts: `GET /`.
  - One order: `GET /{id}`.
  - Form data: `GET /form` (clinics, suppliers, accounts, account requirement) and `GET /form/products` (with on hand, on order, min/max, suggested, pack cost, linked).
  - Create a draft (idempotent): `POST /`.
  - Edit a draft (versioned): `PUT /{id}`.
  - Status actions: `POST /{id}/approve`, `/decline`, `/post`, `/cancel`.
  - Last order: `GET /previous?facilityId&supplierId`.
- **Reorder sheet:** "Create order" now makes a Draft through the same service.

### 5.5 Testing (before it is called done)

- **Unit tests:**
  - suggested quantity;
  - the maximum rule;
  - voucher rules;
  - every status change, allowed and refused;
  - totals with charges;
  - separation of duties.
- **API test suite:**
  - the full Draft → Approved → Posted flow, and Decline and Cancel;
  - each validation message;
  - permissions, including a user from another clinic;
  - duplicate voucher, including two requests at the same time;
  - double-submit gives one order;
  - a stale edit is refused;
  - totals agree in list, detail and print.
- **Browser test suite (headless Edge), the whole flow through the real screens:**
  - light and dark mode;
  - phone width;
  - no console errors.
- **Regression:** the existing Reorder, Suppliers, Requisitions and Receiving suites, and the full backend suite.

## 6. Next phase: receiving against an order (GRN)

Planned:
- Find a Posted order by number, voucher or supplier, and receive only what is still owed.
- Capture the invoice or delivery note, checked by, batch, expiry, bin, and fridge temperature for cold-chain items.
- Post now, or save and post after checking.
- More than one delivery per order, and "Close short" for what will never arrive.

Tshwane's GRN behaviour was mapped on 20 November (see the requisition study notes).

## 7. Decisions (as built, 24 November 2026)

The user asked for the build to go ahead with the recommendations, and added two points: approval needs an approver, and an email goes out when an order is waiting for approval.


1. **Order number:** `PO-000123`, from a database sequence, assigned on first save.
2. **Ordering above the maximum:** allowed, with a typed reason kept on the line and printed (refined by rules 15–16 below). A product with no maximum can always be ordered.
3. **Approver:** a pharmacist with a current SAPC registration who is assigned to the order's clinic and did **not** raise it. This plays the part of Tshwane's Area Pharmacist. Sending for approval emails exactly those pharmacists ("PO-000123 to … needs your approval"). The person who raised the order is emailed when it's approved or declined.
4. **Supplier email:** an option on Post, unticked by default. It is only offered when the supplier has an email address. The email carries the full order and the voucher (no PDF yet).
5. **Existing orders from the Reorder sheet** became drafts in V86. The Reorder sheet now makes a draft and opens it.
6. **Delivery logistics** (route plan, "stock to deliver"): left out.

### 7.1 Rules added after the code review

7. **A draft belongs to the person who raised it.** Only they can change it or send it for approval. Otherwise a pharmacist could edit a colleague's draft, leave the colleague as "raised by", and then approve their own changes.
8. **Cancelling** is open to the person who raised the order, or to anyone who could approve it, so an abandoned order can be cleared away. If the order was waiting for approval, the approvers get a "no longer needs your approval" email; the person who cancelled it does not.
9. **Re-checked at each step.** A supplier, account or product can be switched off while an order waits.
   - Sending checks all three again.
   - Approving checks them before anything is saved. A switched-off product can still be approved at 0 packs.
   - Posting checks the supplier.
   - Each refusal says what to do instead.
10. **Dates are the clinic's dates:**
    - "Expected delivery can't be in the past" uses the clinic's timezone.
    - The list's date filter uses each order's own clinic day, not the server's UTC day.
11. **Closed clinics:**
    - Their orders stay readable, and they stay in the list's clinic filter.
    - They can't raise, change or send orders, and the new-order form leaves them out.
12. **Pack sizes:** the Reorder sheet and purchase orders share one units-per-pack rule (`ProductPackSizes`), so a suggestion becomes the same number of packs on the order.
13. **Vouchers** are unique across the organisation, so the voucher check looks at every clinic's orders, including clinics the person can't see.
14. **Stock on order** has one definition (`StockOnOrder`), used by the Reorder sheet, the product picker and the order rules:
    - units ordered (or approved) less units received;
    - counted from "sent for approval" until the order is received in full or closed short.

    The Reorder sheet now tops up to the maximum counting stock on order, and shows "+N on order" under on hand. Before this, it ignored orders already placed: it suggested ordering stock that was already coming, and the purchase order then refused the suggestion as above the maximum.
15. **"Above the maximum" means by a whole pack or more.** That is, stock would reach the maximum even without the last pack. Suppliers sell whole packs and suggestions round up, so rounding the last pack up never needs a reason.
    - Example: 20 tablets short with packs of 28, one pack is fine and a second needs a reason.
16. **The above-maximum reason is needed to send for approval, not to save a draft.** It's judged against stock levels at the time of sending. A draft is unfinished work, so the Reorder sheet can always make one; the editor then asks for any missing reasons.
