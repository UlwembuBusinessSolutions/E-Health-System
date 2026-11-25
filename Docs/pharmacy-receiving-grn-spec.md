# Receive Order (GRN): Tshwane study and build spec

Pharmacy › Ordering and Receiving › Receive Order. A purchase order has been posted to the supplier; the delivery arrives, is checked against the order, a GRN (goods received note) is issued, and the stock goes on the shelf. This is the last step of [pharmacy-purchase-orders-spec.md](pharmacy-purchase-orders-spec.md).

## 1. What was tested on Tshwane preprod (24 November 2026)

Clinic: Karen Park. Order: our own test order **NDS ORD/26 11 0112** (voucher ULWPOTEST2), approved at 8 packs of Dolutegravir/Abacavir/Lamivudine and 6 packs of Abacavir/Lamivudine 600 mg.

| GRN | What was received | Result |
|---|---|---|
| **GRN/KAR/20261124/001** (id 59) | Dolutegravir 5 of 8 (batch ULWGRN-DTG-A, exp 31-03-2028), Abacavir/Lamivudine 6 of 6 (batch ULWGRN-ABC-A, exp 31-12-2027), invoice ULWINV-112-A | Saved as **Partial**, stock unchanged. Posted: stock rose. |
| **GRN/KAR/20261124/002** (id 60) | Dolutegravir **4 against the 3 still owed** (batch ULWGRN-DTG-B, exp 30-06-2028), no invoice number | Accepted. Posted: **9 of 8** received, order marked **Completed**. |

Stock at Karen Park, measured before and after each step (Stock › Bin Stock List and Stock Movement):

| Product | Before | GRN 001 saved | GRN 001 posted | GRN 002 posted |
|---|---|---|---|---|
| Abacavir/Lamivudine 600 mg (28) | 100 | 100 | **106** | 106 |
| Dolutegravir/Abacavir/Lamivudine (30) | none | none | **5** | **9** |

Each posted GRN line wrote a Stock Movement row: type GRN, reference = GRN number, batch, expiry, +quantity, running balance, pack price, location Main Stores. Earlier GRNs on test order 0110 (GRN/KAR/20261120/001 and 002) show the same partial-then-rest pattern.

## 2. How Tshwane's receiving works

### 2.1 Receive Order list (`Pharmacy/viewgrnorder_list`)
- It lists **GRNs**, not orders. Columns: GRN No, Store, Order Ref., Type, Voucher No, Supplier, Account, Items, Total Value, GRN Received, GRN Posted, GRN Status, PO status, view and print.
- Filters: a date range (the last month by default), a status filter and a clinic. Cards: All GRN, Partial GRN, Received GRN, Completed GRN, Completed GRN value, PO pending items GRN.
- **Issue GRN Receipt** opens the receive screen.

### 2.2 Issuing a GRN (`Pharmacy/po_receive_order`)
- Find the order by **voucher number**. Live suggestions list posted orders as "PO: … Voucher: …".
- The order loads read-only: clinic, type, status, supplier, voucher, order number, ordered/approved/posted by and when, expected delivery.
- GRN details:
  - receiving store (Main Stores);
  - GRN number, automatic: `GRN/{clinic code}/{yyyyMMdd}/{sequence for the day}`;
  - status Pending;
  - **invoice / delivery note number** (required);
  - received by (the user, fixed);
  - checked by (a second person, optional).
- Each line shows per-pack cost, requested quantity and approved quantity. The received quantity starts at the approved quantity. **Expiry date, batch number (scan field) and bin are required.** A tick selects the line.
- Delivery charges can be edited. The totals are lines + charges.
- The page refuses a received quantity above the approved quantity, **in the browser only**.
- A "Decline Order" modal (reason) posts to `stock/insert_declineorder`. It wasn't exercised.

### 2.3 Two steps: receive, then post
- **Receive GRN** saves the GRN as **Partial** (something still owed) or **Received** (all of it). **Stock does not change.**
- **GRN Post** (shown as "GRN Post (Partial Stock Update)" on a partial GRN) puts the stock on the shelf, by batch and expiry, into the chosen bin in Main Stores. It writes the Stock Movement rows, and the GRN becomes **Completed**.
- On a partial GRN, **Create New GRN for Remaining** lists what is still owed, with the remaining quantity pre-filled. The next GRN number is automatic, and the invoice number is optional there. That GRN is received and posted the same way.
- The order's GRN status moves Pending → Partial → Received → Completed.

### 2.4 Afterwards
- The GRN view shows header, linked order and lines. Each line has PO requested/approved, this GRN's quantity and "Short / Extra", meaning the total received across all GRNs against the approved quantity.
- The print is a server-made PDF with signature lines for Received / Posted / Authorized by.
- No way to edit, cancel or reverse a GRN was seen.
- Reports: GRN Summary, GRN Variance Item, GRN Item.

## 3. Tshwane defects we will not copy

1. **Over-receipt is accepted.** The browser check compares with the approved quantity on the first GRN only. A later GRN took 4 against 3 owed; the order reads "+1 extra" and is still **Completed**.
2. **"Checked by" is not saved.** It was entered, and the GRN view shows it empty.
3. **Invoice number** is required on the first GRN and optional on later ones.
4. **The print reports a false discrepancy.** GRN 002's PDF says "DISCREPANCY: short by 4 (expected 8, received 4)": it compares one GRN with the whole order, although 9 had arrived.
5. **Received but not posted:** a GRN can sit "received" while the stock it describes is nowhere in stock.
6. **No reversal and no closing short.** A wrong GRN can't be undone, and an order the supplier will never complete can't be closed.
7. **No record of rejected stock.** There are no damaged, short or wrong-item quantities or reasons. There is also no check of expired batches: the expiry field has no minimum and its script does nothing.
8. **Empty CSRF token** on every receive and post request.
9. **Labels disagree.** The order type reads Depot, Regional Depot and Regional on different pages. The form note says "Amount = Request Qty × Per Pack Cost", but the amount uses the received quantity.
10. **Bin per receipt:** the bin is chosen on every receipt line, so one product's stock can be split across bins by accident.

## 4. eHealth design

### 4.1 One step, on top of the existing receipts

A GRN is an ordinary **stock receipt** (Pharmacy › Receive, `PharmacyReceiptService`) linked to the purchase order. Everything that already guards receiving applies unchanged:
- one ledger transaction for the whole receipt;
- batches with lot and full expiry date, and expired stock refused;
- rejected units with a reason (damaged / short / wrong item / near expiry), which are never stocked;
- the cold-chain temperature and cold-box check;
- serial numbers;
- the scheduled-medicines register;
- idempotency keys;
- reversal while the stock is unused;
- the audit log.

Saving the GRN is posting it: a review step comes first on screen, so there is no "received but not on the shelf" state (defect 5).

### 4.2 Rules

| Rule | Decision |
|---|---|
| Who receives | Anyone with Pharmacy manage access who is assigned to the order's clinic. "Received by" is the signed-in person; "checked by" is optional and saved. |
| Which orders | Posted orders still owed a delivery (Awaiting or Part received). Not drafts, orders waiting for approval, approved-but-not-posted, declined, cancelled, fully received or closed-short orders. The clinic must be open. |
| Quantities | Whole packs. The units stocked are packs × units per pack (the order line's pack size). |
| Too much | Refused on the server: accepted packs on a line can't exceed what is still owed (approved − received). Extra stock goes through the ordinary Receive screen. |
| Rejected units | Recorded per batch with a reason, and not stocked. They stay owed, so the order shows Part received until they're replaced or the order is closed short. |
| Batches | A line can arrive in several batches. Lot and full expiry date are required for expiry-tracked products. A batch is expired the day after its expiry date **at the clinic**: the GRN checks this against the clinic's timezone. The ordinary Receive screen's check uses the server's (UTC) date, so for two hours after midnight it accepts yesterday's expiry. That is a known gap there. |
| Cold chain | Temperature (and cold box) required for cold-chain products, as on the Receive screen. |
| Invoice | An invoice or delivery note number is required on **every** GRN (defect 3). |
| Price | Stock is valued at the order's pack cost. The invoice pack cost may be recorded per batch, and a difference is flagged on the GRN. |
| Close short | On a posted order with something still owed, with a reason. The order stops counting as on order. |
| Reverse a GRN | The existing receipt reversal, allowed while the stock is unused. The packs become owed again and the delivery status is recalculated. |
| GRN number | `GRN-000123`, from its own sequence. Direct receipts stay `RCV-000123`. |
| Emails | None. Every GRN, reversal and close-short goes in the order's history and the audit log. |

### 4.3 Delivery status (on the purchase order)
- **Awaiting:** posted, nothing received yet.
- **Part received:** some received, some still owed.
- **Received:** every approved line received in full.
- **Closed short:** closed with a reason while something was still owed.

Stock on order is approved − received for Awaiting and Part received orders. It is nothing once an order is Received or Closed short.

### 4.4 Data (migration V87)
- `pharmacy_receipts`: + `purchase_order_id` and `checked_by_name`.
- `pharmacy_receipt_lines`: + `purchase_order_line_id` and `invoice_pack_cost`.
- `pharmacy_purchase_orders`: + closed-short by, name, at and reason.
- A new sequence for GRN numbers.

### 4.5 API

| Method | Path | Notes |
|---|---|---|
| GET | `/api/v1/pharmacy/purchase-orders/{id}/receive-form` | Order, lines with outstanding packs, product flags (expiry, cold chain, serial). |
| POST | `/api/v1/pharmacy/purchase-orders/{id}/receipts` | Issues a GRN. `Idempotency-Key` header and the order's version. |
| POST | `/api/v1/pharmacy/purchase-orders/{id}/close-short` | Reason and version. |
| GET | `/api/v1/pharmacy/grns` | GRN list: filters, counts, paging. |
| GET | `/api/v1/pharmacy/grns/{receiptId}` | GRN view and print. |
| POST | `/api/v1/pharmacy/grns/{receiptId}/reverse` | Reason required. |

### 4.6 Screens (eHealth style, light and dark, phone)
- **Receive orders:**
  - "To receive": posted orders still owed, with overdue ones marked;
  - "GRNs": every GRN, with filters, status cards and CSV.
- **Receive delivery** (from the order or the list):
  - owed packs per line;
  - batch rows (lot, expiry, packs, rejected + reason, invoice cost, cold-chain fields);
  - "Receive everything owed";
  - live totals, then a review step before posting.
- **GRN view and print:** header, the order it belongs to, lines with what this GRN took and what is still owed, signatures, and Reverse (with a reason).
- **Purchase order page:**
  - Receive delivery and Close short buttons;
  - a Deliveries section listing the GRNs;
  - received/owed per line;
  - receipts, reversals and close-short in the history.

## 5. Test plan
- **Unit tests** for every rule: owed packs, over-receipt, rejected units, status changes, close short, reversal arithmetic, and which order states can be received.
- **API suite** on the tshwane tenant's posted orders:
  - full receipt; part then rest; three GRNs on one order;
  - several batches on a line; rejected units; an expired batch; a missing lot or expiry; cold-chain checks;
  - too much; zero received;
  - orders that can't be received;
  - concurrent GRNs on one order, a retried submit, a stale page;
  - someone not assigned to the clinic, view-only staff;
  - close short; reversing a GRN, and the refusal once the stock is used.
  - After each case, check stock on hand, ledger rows, stock on order, the Reorder suggestion, delivery status, history and audit rows.
- **Browser suite** (desktop light/dark, phone): the list, the receive screen, the GRN view and print, and the purchase order's new sections.
