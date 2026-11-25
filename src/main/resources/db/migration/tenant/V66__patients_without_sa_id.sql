-- Patient Registration -> Nationality, as in the City of Tshwane's form:
-- South African (SA ID number), Non-South African (passport and/or asylum or
-- refugee permit number) or Non-Documented (no document at all). Only South
-- Africans have an SA ID number, so it is no longer required; for everyone
-- else the date of birth and sex are entered at the desk.
--
-- citizenship_status now says which:
--   SA_CITIZEN / PERMANENT_RESIDENT  read from the SA ID number, as before
--   FOREIGN_NATIONAL                 Non-South African
--   UNDOCUMENTED                     Non-Documented
-- and the SA ID number is there exactly when the patient is South African.
-- (Their country of citizenship is patient_profiles.citizenship_country.)
ALTER TABLE patients
    ALTER COLUMN id_number DROP NOT NULL,
    ADD COLUMN asylum_number VARCHAR(30),
    ADD CONSTRAINT patients_citizenship_status_check
        CHECK (citizenship_status IN ('SA_CITIZEN', 'PERMANENT_RESIDENT', 'FOREIGN_NATIONAL', 'UNDOCUMENTED')),
    ADD CONSTRAINT patients_id_number_for_south_africans_check
        CHECK ((id_number IS NOT NULL) = (citizenship_status IN ('SA_CITIZEN', 'PERMANENT_RESIDENT')));

-- Finding a patient by their passport or asylum number (search, and the
-- "already registered" check that stands in for the SA ID number's).
CREATE INDEX idx_patients_passport_number ON patients (UPPER(passport_number)) WHERE passport_number IS NOT NULL;
CREATE INDEX idx_patients_asylum_number ON patients (UPPER(asylum_number)) WHERE asylum_number IS NOT NULL;
