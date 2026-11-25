-- Patient Registration: the country a patient is a citizen of (South Africa
-- for an SA citizen; another country for a permanent resident, whose SA ID
-- number says they are not a citizen) and, for an employed patient, where
-- they work.
ALTER TABLE patient_profiles
    ADD COLUMN citizenship_country VARCHAR(60),
    ADD COLUMN work_address VARCHAR(300);

-- An SA citizen's ID number already says South Africa.
UPDATE patient_profiles pp
SET citizenship_country = 'South Africa'
FROM patients p
WHERE p.id = pp.patient_id
  AND p.citizenship_status = 'SA_CITIZEN'
  AND pp.citizenship_country IS NULL;

-- Employer details only belong to an employed patient (the form now asks
-- "Is the patient employed?" first).
UPDATE patient_profiles
SET employer_name = NULL, occupation = NULL, work_contact_number = NULL
WHERE employment_status IS NULL OR employment_status NOT IN ('EMPLOYED', 'SELF_EMPLOYED');
