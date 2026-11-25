-- Patient Registration -> Gender, asked of every patient (documented or not),
-- as in the City of Tshwane's form. Separate from patients.gender, which is
-- the patient's sex: read from the SA ID number, or entered at the desk for a
-- Non-South African or Non-Documented patient. Gender starts as the sex but
-- can differ (e.g. non-binary), and can be updated later with a reason.
ALTER TABLE patient_profiles
    ADD COLUMN gender_identity VARCHAR(20)
        CHECK (gender_identity IN ('MALE', 'FEMALE', 'NON_BINARY', 'OTHER', 'PREFER_NOT_TO_SAY'));

-- Until now the sex was the only answer: start everyone's gender from it.
INSERT INTO patient_profiles (patient_id, gender_identity, updated_at)
SELECT p.id, CASE p.gender WHEN 'MALE' THEN 'MALE' WHEN 'FEMALE' THEN 'FEMALE' ELSE 'OTHER' END, now()
FROM patients p
WHERE NOT EXISTS (SELECT 1 FROM patient_profiles pp WHERE pp.patient_id = p.id);

UPDATE patient_profiles pp
SET gender_identity = CASE p.gender WHEN 'MALE' THEN 'MALE' WHEN 'FEMALE' THEN 'FEMALE' ELSE 'OTHER' END
FROM patients p
WHERE p.id = pp.patient_id AND pp.gender_identity IS NULL;
