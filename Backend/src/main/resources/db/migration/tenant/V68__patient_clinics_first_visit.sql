-- A clinic is also added to a patient's clinics when a visit is first opened
-- for them there (a token at the desk, "Start visit", a walk-in linked to
-- their record, a transfer), so their record always shows every clinic they
-- attend: FIRST_VISIT, as opposed to registering there or being added from
-- another clinic on purpose.
ALTER TABLE patient_clinics
    DROP CONSTRAINT patient_clinics_how_joined_check,
    ADD CONSTRAINT patient_clinics_how_joined_check
        CHECK (how_joined IN ('REGISTERED_HERE', 'FROM_ANOTHER_CLINIC', 'FIRST_VISIT'));
