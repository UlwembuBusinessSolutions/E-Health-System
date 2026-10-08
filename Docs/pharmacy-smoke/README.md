# Pharmacy smoke tests

Node scripts that exercise the pharmacy module against a **running backend** (and Vite for the UI scripts).
Use a scratch database, never a real one: the scripts create staff, suppliers, products and stock.

Run in order (state is passed through `state.json`, git-ignored):

    node setup.mjs        # org admin, Main Pharmacy facility, two licensed pharmacists
    node stock.mjs        # suppliers, products, receiving, adjustments, ledger, concurrency
    node dispensing.mjs   # FEFO, partial dispensing, collection, witness, register (needs psql)
    node operations.mjs   # counts, purchase orders, opening balance, register, serials
    node partial-dispensing.mjs  # short stock: dispense part now, the rest after a restock (needs psql)
    node import.mjs       # CSV import: check verdicts, products created, receipts per invoice, register, undo (needs psql)
    node import-ui.mjs    # CSV import screens in a real browser
    node prescribing.mjs  # doctor searches stock, stock limits, buy list, pharmacy sync (creates a clinic and doctor; needs psql)
    node prescribing-ui.mjs  # the prescribing screen, pharmacist screen and printed prescription in a browser (run prescribing.mjs first)
    node offline-ui.mjs   # offline dialog, bar and back-online notice in a browser
    node seed-demo.mjs    # adds realistic prescriptions to the dispensing queue (run prescribing.mjs first)
    node vitals-bypass.mjs     # starting a consultation with and without vitals (run prescribing.mjs first)
    node vitals-bypass-ui.mjs  # the same in a browser
    node diagnoses.mjs         # diagnosis search, adding a new one, counts (run prescribing.mjs first)
    node diagnoses-ui.mjs      # the diagnosis search box in a browser
    node continue-consultation.mjs     # carrying on after a transfer: offer, copy of notes and diagnoses, counts (run prescribing.mjs first)
    node continue-consultation-ui.mjs  # the same in a browser
    node patient-consultations.mjs     # the patient's consultations across visits, amended ones, other patients (run prescribing.mjs first)
    node patient-consultations-ui.mjs  # the list, search by diagnosis, opening and editing from it in a browser
    node ui-check.mjs     # every pharmacy page at phone and desktop width
    node ui-flow.mjs      # real-browser stock adjustment

Environment: `API_BASE` (default http://localhost:8095), `WEB_BASE` (http://localhost:5174),
`PSQL` (path to psql), `PGPORT` (5543), `PLAYWRIGHT_MODULE` (path to the playwright package).
