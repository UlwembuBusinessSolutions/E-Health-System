# Pharmacy › Requisitions, Ordering & Receiving — delivery plan

Replicates the City of Tshwane flows studied and tested live on preprod on
2026-11-20 (Requisition, Create Issue, Purchase Order, Receive Order / GRN),
fixes the Tshwane defects found in that testing, and emails people at each
step. Screens: design canvas "Requisitions, Ordering & Receiving — UI design"
(https://claude.ai/artifact/PWeweqTEJqaCa5BZFQn3SX).

## How it works end to end

```
Supplier ──PO──▶ Store (Main) ──Requisition + Issue──▶ Demander (ward/room) ──Dispense──▶ Patient
          GRN posted          approve, issue by batch               (Phase 3)
```

- Store stock comes in only from posted deliveries (GRNs) and goes out through
  issues, write-offs and count adjustments.
- Demander stock comes in only from issues and goes out through dispensing and
  count adjustments. Same model as Tshwane's Stock Movement ledger.

## What we copy from Tshwane, and what we fix

| Tshwane behaviour (seen live) | Ours |
|---|---|
| Requisition: Draft → Submitted → Approved / Declined → Issued; numbers KAR-RQ/26-11-0189, ISS-2026-0019 | Same steps, plus **Part-issued**. Numbers RQ-000120 / ISS-000041, matching our PO-/RCV- style |
| Demander's rules (authorised items only, frequency + day, max value, urgent allowed, pharmacist approval) are stored but **not enforced** | Enforced when submitting. Off-schedule needs a reason; above the max value is blocked; non-authorised items can't be added |
| Requester can approve their own requisition | Not allowed when the demander needs pharmacist approval |
| Unticking a line at approval **deletes it** | Line stays at 0 with the approver's note |
| Line amounts keep the requested value after approval | Values follow the approved quantity everywhere, print included |
| **Decline button approves the requisition** (nested form) and drops the reason | Decline needs a reason and declines |
| Issue: one batch per line, picked by hand; can issue more than a batch holds or more than approved | Batches auto-picked earliest expiry first, several per line allowed; capped at approved and at what each batch holds; expired never offered; short-dated flagged |
| Short issue closes the requisition and the rest is lost | Rest stays outstanding (Part-issued) or is closed on purpose with a reason |
| PO: Draft → Approve PO → Post; GRN: Partial / Received → GRN Post (stock moves only when posted) → Completed; "Create New GRN for Remaining" | Same flow and statuses. Plus **Close short** for undelivered items |
| GRN "Checked By" typed but never saved | Staff picker, saved and shown |
| One global stock-take switch blocks requisitions, orders and receiving at every clinic | Only the store being counted is blocked |
| No emails | Emails at every hand-over (below) |

## Phases

Each phase ends with:

- backend unit tests;
- an API test suite;
- headless-browser tests of every screen;
- email captures checked;
- audit entries checked;
- dark mode and phone width checked;
- the full existing suite still green.

### Phase 0 — Foundations (no visible screens)

1. **Demander stock locations** (migration V84):
   - `pharmacy_stock_locations` gains `kind` (STORE | DEMANDER) and `demander_id`.
   - A demander gets its own location on its first issue.
   - Existing locations become STORE.
2. **Dispensing stays on store stock.** Allocation only draws from STORE locations, so ward stock can never be dispensed by accident. Today's behaviour is unchanged.
3. **Stock views** (Stock, Ledger, Overview) show store vs demander stock with a filter. Counts can count a demander location.
4. **Pharmacy notifications service.**
   - Emails are sent after the database commit (never for a rolled-back save) and built from our existing branded template.
   - A new "items table" building block lists lines.
   - Every email sent is written to the record's history (no clinical text).
   - Per-organisation switches: pharmacy emails on/off; supplier emails on/off.
5. **Per-store count lock.** While a count is open on a store, issuing from it and posting deliveries into it are refused with a clear message.

### Phase 1 — Requisitions (migration V85)

1. Tables:
   - requisitions;
   - requisition lines (requested, approved, issued quantities and notes);
   - issues and issue lines (batch, quantity, cost);
   - requisition events (history).
   - Optimistic version on the requisition, as on suppliers and demanders.
2. **Raise:** ward staff pick their demander and see its cost centre, budget left and rules.
   - Products are added from a search box or via "all below minimum", "copy last requisition" and "use all suggested".
   - Suggested quantity = demander max − demander stock.
   - Save draft or Submit.
3. **Review:** the approver sees ward stock, min/max and store stock per line, and sets approved quantities (0 = not approved, with a note). Then **Approve** or **Decline** (reason required).
4. **Issue:** from the store, batches allocated automatically, editable.
   - One stock transaction moves stock: transfer out of the store and transfer into the demander's location, valued at batch cost.
   - Double-click safe (idempotency key).
   - A short issue gives Part-issued, unless the rest is closed with a reason.
5. **List and dashboard:**
   - status cards and the Ready-to-issue queue (Emergency → Urgent → oldest);
   - quick views: To review, To issue, My wards;
   - one "next step" button per row.
6. **Print:** requisition and issue note, using the browser print dialog like prescriptions.
7. **Backlog items this unlocks:**
   - the demander Issues tab;
   - the accounts' Usage and Remaining columns (issue values this financial year);
   - min/max suggested from the demander's own issues;
   - the requisition settings, now enforced.

### Phase 2 — Ordering & Receiving (migration V86)

1. **Purchase orders gain:**
   - status: Draft, Approved, Sent, Part-received, Received, Closed short, Rejected;
   - order type: Regional Depot, DDV, Buy-out;
   - voucher number (unique);
   - account (cost centre);
   - approved by/at, sent at, emailed to;
   - reasons, version;
   - per-line approved and received quantities.
2. **Order screens:** list with status cards and delivery progress; detail with Approve / Reject → Send (optionally email the supplier) → Receive → Close short.
3. **Receiving against an order:**
   - Find the order by number, voucher or supplier. Only lines still owed are shown, and you can't receive more than is owed.
   - Capture invoice/delivery note, checked by, batch, expiry, bin, and fridge temperature for cold-chain items.
   - **Post now**, or **save as received** and post after checking.
   - The current "receive without an order" stays.
4. The Reorder sheet's "Create order" makes a Draft PO.
5. The supplier list's **Open / Completed PO** columns and the PO/GRN statuses on the supplier's Transactions tab become real (they're in the backlog today).

### Phase 3 — Dispensing from demander stock (Tshwane parity, switchable)

- Per clinic: dispense from the store (today) or from a dispensing demander.
- Demanders with "Dispensing" switched on are listed with "x/y items available" for the prescription. Batches come from that demander.
- Off by default so nothing changes for clinics until they choose it.

### Phase 4 — Release

1. Server update package for V84–V86 in `deploy/` (double-click .cmd + API-driven .ps1, as before).
2. Update the backlog file and the memory notes.

## Emails

| When | To | Template |
|---|---|---|
| Requisition submitted | Pharmacists who can approve for that store's clinic | "A requisition needs your approval" |
| Approved / declined | Requester + demander's head of unit | Decision, with approved lines or the reason |
| Issued / part-issued | Requester + head of unit | Issued vs still owed, issue note number |
| Rest closed | Requester | What won't be issued and why |
| PO sent (optional per order) | Supplier's order email | Full order lines, delivery details, voucher. Reply-to = the pharmacy |
| Delivery posted | Whoever created the order | What arrived, what is still owed |
| Order closed short | Whoever created the order | What was never delivered |

Every send goes through the existing mail settings (per-organisation SMTP)
and the dev capture folder.

## Permissions

| Action | Who |
|---|---|
| Raise a requisition | Anyone with Pharmacy view or manage |
| Approve / decline / issue | Pharmacy manage **and** a current pharmacist (SAPC) registration when the demander needs pharmacist approval. Never the requester in that case |
| Create / approve / send a PO | Pharmacy manage; approver ≠ creator |
| Receive / post a delivery | Pharmacy manage |

Every save writes the audit log, and no-change saves write nothing, as in the
rest of Pharmacy.

## Decisions needed before or during the build

1. **Above the max requisition value:**
   - (a) block it, or
   - (b) allow it with a second approval. Tshwane's wording says "needs DD authorisation". Recommended: (a) to start.
2. **Approve more than requested?** Recommended: no, cap at the requested quantity.
3. **Supplier email with a PDF attachment?** Server-side PDF needs a library. Recommended: the email itself carries the full order in phase 2, with the PDF as a follow-up.
4. **Dispensing from demander stock (phase 3):** wanted for all clinics, or only those that switch it on? Recommended: switch per clinic.
5. **Number formats:** RQ-000120 / ISS-000041 (ours), or Tshwane-style KAR-RQ/26-11-0189?
6. **Short-dated warning:** 30 days on issue; 6 months on receipt (warn, can accept). OK?

## Risks and how they're handled

- **Changing where stock lives.** Demander locations are new, dispensing keeps reading store stock, and the existing pharmacy suites (ledger, receiving, counts, dispensing) must stay green after phase 0.
- **Emails to real suppliers.** Optional per order, switched off per organisation by default until SMTP is confirmed.
- **Two people acting at once.** Version checks (as on suppliers and demanders) and an idempotent issue/post.
