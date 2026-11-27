# Products and diagnoses seeder

Loads a tenant's pharmacy products and clinical reference data through the running API. It doesn't touch the database directly.

| What | From | Result |
|---|---|---|
| Products | `data/master-product-list.json` (the 469 rows of *COT-Ulwembu Master Product List_MM.xlsx*, read the same way as Pharmacy → Product Catalogue → Import) | Product Catalogue entries, stocked at the pharmacy you name |
| Diagnoses | `reference-data/Standard Treatment Guideline medication linked to Diagnosis.xlsx` | ICD-10 conditions and diagnoses (499), each linked to its catalogue medicines (about 1,490 links) |
| Allergies | `reference-data/allergies.csv` | The ATC allergy list (6,439) |
| Opening stock (optional) | `-OpeningStock N` | N packs at the pharmacy for every medicine linked to a diagnosis (lot `OPEN-<year>`) |

## Run

```powershell
cd Backend\seed
.\Seed-ProductsAndDiagnoses.ps1 -BaseUrl http://localhost:8081 -TenantSlug tshwane -PharmacyCode TSH-PHARM `
    -AdminEmail <organisation administrator> -PharmacistEmail <pharmacist at that pharmacy> -OpeningStock 30
```

The script asks for both passwords. Don't put passwords on the command line or in a file.

**You need:**
- the backend running;
- an organisation administrator (for the diagnoses and allergies);
- a pharmacist assigned to the pharmacy (for the products and stock). Accounts that must sign in with MFA can't be used.

Products have to be loaded before diagnoses, because the guideline links point at catalogue products. The script runs the steps in that order.

## Running it again

| Data | What happens |
|---|---|
| Products | updated, not duplicated |
| Diagnosis links | your earlier link and review decisions are kept |
| Allergies | reported as already there |
| Opening stock | loads only once per pharmacy; a second run says so and skips it |

Use `-SkipProducts` or `-SkipDiagnoses` to run one part only.

## Afterwards

About 220 guideline lines are close matches that weren't linked automatically. Review them under Clinical Services → Medicines & allergies → Link medicine → *Guideline lines to review*.
