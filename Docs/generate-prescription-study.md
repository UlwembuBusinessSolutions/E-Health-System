# Generate Prescription — study of the City of Tshwane flow

Studied on e-health.tshwane.gov.za/preprod on 25 Nov 2026 (read only), on test visit VST261118-01 (Karen Park).
This is the basis for building Generate Prescription in eHealth (Patient Care → Consultation → Plan).

## Where it lives

- Each consultation form's Plan step has **Generate Prescription** (`openPrescription()` in `Outpatients.js`).
- It opens `Outpatients/generate_prescription/{patientId}/{visitId}` in a frame. Once a prescription exists, it opens `outpatient_prescription/{patientId}/{visitId}` to view it.
- The page polls the visit (`Visitors/checkdatafill`) while it is open.

## What the page shows

| Area | Contents |
|---|---|
| Patient | Name, ID number, MPI, sex, age, date, photo |
| Visit | Visit number, consultation room, prescription number (`KAR-RX/26-11-0028/0`: clinic code, year-month, sequence, revision) |
| Prescriber | Prescriber name, clinic name, contact number, address, logo |
| Diagnosis | The visit's diagnoses as chips. "+" adds one from the ICD search (`fetchicddatasprescribe`, `opdputpatient_multi_diaginsertprescribe`); "×" removes one |
| Allergies | "+" records an allergy. On open, `checkAllergies` warns "Allergies are not define, so you continue prescription your own risk" when the patient's allergy status (Yes / No / Unknown) was never recorded |
| Follow-up | Next visit date, clinic schedule, appointment slot (Appointment module) |
| Medicine grid | One row per medicine: Formulation, Product (brand), Dose, Form, Interval (12h, bd, TDS, 8h…: `getInterval`), Duration, Repeats, Calc. (quantity calculated), Instruction (Take, PO…: `getMedinst`), Qty issued, Batch (`getbetchnumber`), BP, Consultation (dispense from the room's stock) |
| Dispense from | Pharmacy, or Consultation Room (the room's own stock: `Roomtoroom/*`) |
| Switch to protocol | Treatment protocols (229, each with an ICD-10 code, e.g. "Hypertension in adults I10") and regimens (`regimenList`); hypertension steps 1–5 |
| CCMDD | The patient's chronic medicine pick-up point (`ccmdddLists`) |
| Totals | Item count and total cost (R), from the product prices (`getPriceOfProd`) |
| Interventions | ICD code, problem (cost, duplication, drug allergy, drug–drug / drug–diet / drug–disease / drug–lab interaction, high dosage, missed dose), cost × packs = final cost, batch, intervention; medicine label |
| Notes, signature | Free notes; the prescriber's signature image |
| Checks | "Please verify patient's prescription history before submitting" (tick); prescription history (`Pharmacy/prescription_history`) |

## How the medicines are filled in

1. When the visit has a diagnosis, the grid is **filled from the medicines linked to that diagnosis** (System Settings → ICD 10 → Link Medicine). It calls `diagnosis_medLists` and `fetch_regimen_from_prescriptions`. Example: Anaemia, macrocytic gives "Folic 5mg Tablet; 28 Tablet", with stock on hand 533.
2. The prescriber removes or adds rows. Products come from the catalogue with their stock (`getProduct_Medicine_details`).
3. A protocol or regimen fills rows instead (`getRegimenByprotocols2`).
4. Dose × interval × duration gives the quantity (`Calc.`), in packs.
5. **Prescribe** saves it and hands the prescription to the pharmacy (or the consultation room) to dispense.

## What eHealth now has ready for it (V91)

- **Diagnoses with conditions**, and **Link Medicine** (Settings → ICD-10): 499 guideline diagnoses with 1,721 medicine lines. About 88% link to Product Catalogue products automatically; the rest wait on a review list. Clinicians read a diagnosis's medicines from `GET /api/v1/reference/diagnoses/{id}/medicines`.
- **Allergies** (Settings → Allergies): 6,449 coded allergies (ATC codes). An allergy covers the catalogue products in its ATC class, or of its substance. `POST /api/v1/reference/allergies/conflicts` returns which prescribed products clash with the patient's allergies.
- **Already built before:** prescriptions with the prescriber's registration number, the dispensing point per clinic, stock-aware medicine search, the prescription print.

## Proposed eHealth flow (to build next)

1. **Plan → Generate prescription.** This opens the prescription workspace for the visit, already showing:
   - the patient, the visit and the prescriber with their registration number;
   - the clinic, and the pharmacy that dispenses for it.
2. **Diagnoses** come from the consultation's Diagnosis part. Each one fills in its linked medicines as suggested rows, which the prescriber keeps or removes.
3. **Allergies:**
   - The patient's coded allergies are recorded here (add or remove from the allergy list).
   - Never asked: a warning that must be acknowledged before prescribing.
   - Every medicine row is checked. A clash shows on the row, and prescribing it needs a reason (recorded as an intervention).
4. **Rows:**
   - Product, dose, interval, duration and repeats; the quantity is calculated.
   - Stock is shown, plus the cost per row and in total.
   - Medicines not linked to any of the visit's diagnoses can be added; they are marked "not in the guideline for this diagnosis" and need a reason.
5. **Prescribe:** signed by the prescriber, with the prescription number. It goes to the dispensing point's queue, the existing pharmacy flow.
6. **Later:** protocols and regimens, CCMDD, interaction checks, labels.
