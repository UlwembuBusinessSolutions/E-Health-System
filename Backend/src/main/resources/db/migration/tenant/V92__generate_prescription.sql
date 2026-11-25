-- Patient Care -> Consultation -> Generate prescription (City of Tshwane's
-- Generate Prescription): diagnoses that bring their guideline medicines,
-- the patient's coded allergies checked against every medicine, labels,
-- notes, costs, and the prescription sent to the dispensing pharmacy.

-- The patient's allergies, from the allergy list (Settings / Medicines &
-- allergies). Removing one keeps the row (removed_at), so the record shows
-- what was known when.
CREATE TABLE patient_allergies (
    id             UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    patient_id     UUID NOT NULL REFERENCES patients (id),
    allergy_id     UUID NOT NULL REFERENCES allergies (id),
    reaction       VARCHAR(300),
    recorded_by    UUID NOT NULL REFERENCES users (id),
    recorded_at    TIMESTAMPTZ NOT NULL,
    removed_by     UUID REFERENCES users (id),
    removed_at     TIMESTAMPTZ,
    removal_reason VARCHAR(300),
    CHECK ((removed_at IS NULL) = (removed_by IS NULL))
);
CREATE UNIQUE INDEX uq_patient_allergies_active ON patient_allergies (patient_id, allergy_id) WHERE removed_at IS NULL;

-- "Asked, and the patient knows of no allergies": recorded so a prescriber
-- isn't warned again, and cleared the moment an allergy is added.
CREATE TABLE patient_allergy_reviews (
    patient_id   UUID PRIMARY KEY REFERENCES patients (id),
    no_known     BOOLEAN NOT NULL,
    confirmed_by UUID NOT NULL REFERENCES users (id),
    confirmed_at TIMESTAMPTZ NOT NULL
);

-- What the prescription was for, as chosen when prescribing.
CREATE TABLE prescription_diagnoses (
    prescription_id UUID NOT NULL REFERENCES prescriptions (id),
    diagnosis_id    UUID NOT NULL REFERENCES diagnoses (id),
    code            VARCHAR(30),
    name            VARCHAR(200) NOT NULL,
    sort_order      INTEGER NOT NULL,
    PRIMARY KEY (prescription_id, diagnosis_id)
);

-- The prescriber's notes, the total cost when prescribed, and the patient's
-- allergies as they were then ([{code, name}], or "none known").
ALTER TABLE prescriptions ADD COLUMN notes VARCHAR(2000);
ALTER TABLE prescriptions ADD COLUMN total_cost NUMERIC(14, 2);
ALTER TABLE prescriptions ADD COLUMN allergies_snapshot JSONB;
-- The clinic visit it was written on. When the clinic's patients are
-- dispensed at another facility, the prescription itself belongs to the
-- patient's visit there (so the pharmacy's queue has it).
ALTER TABLE prescriptions ADD COLUMN prescribed_on_visit_id UUID REFERENCES visits (id);

-- Per medicine: repeats, the prescriber's note for the pharmacy/patient, the
-- unit price when prescribed, and - when the medicine clashes with an
-- allergy or isn't in the guideline for the chosen diagnoses - what was
-- flagged and the prescriber's reason for going ahead.
ALTER TABLE prescription_items ADD COLUMN repeats INTEGER NOT NULL DEFAULT 0 CHECK (repeats BETWEEN 0 AND 11);
ALTER TABLE prescription_items ADD COLUMN item_note VARCHAR(500);
ALTER TABLE prescription_items ADD COLUMN unit_price NUMERIC(14, 4);
ALTER TABLE prescription_items ADD COLUMN warning VARCHAR(20) CHECK (warning IN ('ALLERGY', 'OFF_GUIDELINE', 'BOTH'));
ALTER TABLE prescription_items ADD COLUMN warning_detail VARCHAR(500);
ALTER TABLE prescription_items ADD COLUMN override_reason VARCHAR(500);
ALTER TABLE prescription_items ADD CONSTRAINT chk_prescription_items_override CHECK (warning IS NULL OR override_reason IS NOT NULL);
