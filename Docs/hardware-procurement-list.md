# Hardware & Device Procurement List

Extracted from `FRS-Module... (2).docx`. This lists every physical device the
FRS requires, references, or assumes clinics will need — not the software/API
integrations (e.g. medical aid claims switch, GIS address verification),
which are vendor services, not hardware to purchase.

Status: **extraction from the FRS, not a finalised procurement spec.** Several
items are explicitly marked in the source document as vendor-undecided or
optional-with-a-software-fallback; those are called out below.

## 1. Biometric capture hardware

| Device | Purpose | Source | Notes |
|---|---|---|---|
| Fingerprint scanner/reader | Staff login (IAM-US-007); patient identification at registration and return visits (PREG-US-010, PREG-US-011); occupational health identity verification (OCCH-US-005) | IAM-US-007, PREG-US-010/011, BIOM-US-001/002/003, OCCH-US-005 | **Vendor not yet selected** — flagged in the FRS as open item **OI-016**. The system is built against a hardware-abstraction layer specifically so the vendor can be chosen later without an application rewrite (BIOM-US-001). Manual fallback (password login, manual search/verification) is mandatory whenever a reader is unavailable or fails. |
| Facial capture camera | Captures a patient's facial biometric at registration, alongside the fingerprint (PREG-US-011, BIOM-US-002) | PREG-US-011, BIOM-US-002 | Same hardware-abstraction/fallback rule as the fingerprint scanner applies. May be a dedicated camera or a workstation-integrated webcam — the FRS doesn't mandate which. |

## 2. Document & identity capture hardware

| Device | Purpose | Source | Notes |
|---|---|---|---|
| Barcode scanner | Scans the barcode on an SA ID book/card or passport at registration to auto-populate the form | PREG-US-013, BIOM-US-006 | Paired with GIS address verification (a software integration, not hardware). |
| Signature pad | Captures the patient's electronic signature for consent at registration | PREG-US-012 | "Given a signature pad is connected" — the FRS treats this as connected peripheral hardware, not a touchscreen/mouse signature. |
| Document scanner | Scans paper documents (ID copies, chronic-care programme paperwork) and converts them to PDF for attachment to the record | PREG-US-013, CSCC-US-003 | Flatbed or sheet-fed not specified. |

## 3. Printers

| Device | Purpose | Source | Notes |
|---|---|---|---|
| Thermal ticket printer | Prints queue tickets at check-in | Queue/ticket implementation notes (Epic 5 area) | Explicit **PDF fallback** exists — a thermal printer is not a hard requirement, just the preferred path. |
| Label printer | Prints a patient ID label carrying name, MPI number and a scannable barcode | PREG (registration) | Explicit **PDF fallback** — "Given no label printer is configured, Then the label can be produced as a PDF for standard printing." |
| Standard/network printer | Baseline printing for both fallbacks above, plus general document printing (chronic care documentation, audit log exports, etc.) | Multiple (fallback path for the two rows above; AUDT-US-006 CSV/PDF export) | This is the one printer every site needs regardless of whether thermal/label printers are purchased. |

## 4. End-user computing devices

| Device | Purpose | Source | Notes |
|---|---|---|---|
| Clinic desktop workstations | Primary device for reception, nursing, and clinical staff running the web frontend | Technical architecture section ("Must render usably on clinic desktop and tablet") | Standard business desktop/laptop spec — no unusual requirement called out. |
| Tablets | Clinic use where a desktop isn't practical; UI is explicitly required to be responsive down to tablet size | Technical architecture section | Same web frontend, no separate app. |
| Low-end Android smartphones/tablets | Mobile Health Worker App (MHWA) — used in the field for home visits, community health work, under poor/no connectivity | MHWA-US-007 | The FRS calls for defining a **minimum device specification** and testing against it in a physical device lab, rather than naming a specific model — procurement should pin down that baseline spec before buying units. |

## 5. Explicitly *not* required as hardware

Worth noting so these aren't mistakenly added to a procurement budget:

- **Vitals capture (BP, temperature, respiratory rate, SpO2, etc.)** — the FRS specifies manual data entry only. No connected vital-signs monitor, BP machine, or pulse oximeter integration is described anywhere in the document.
- **Payment/card terminals** — Private Billing (PBIL) submits claims to a medical aid claims switch (a network/software integration, vendor TBD), not a point-of-sale card machine.
- **Servers, network switches, routers, UPS units** — not mentioned. Storage is specified as encrypted cloud object storage, implying this is a hosted/cloud platform rather than on-premise server infrastructure the clinic must buy.

## 6. Open procurement decisions the FRS flags directly

- **OI-016 — biometric hardware vendor selection.** Explicitly called out as unresolved; the device-abstraction architecture (BIOM-US-001) exists specifically so this decision can be made independently of the software build.
- **Claims-switch vendor** (PBIL) — not hardware, but listed here since it's the other major "vendor TBD" procurement item in the same document, and private billing requirements are themselves marked indicative-only pending a confirmed private-hospital tenant.
