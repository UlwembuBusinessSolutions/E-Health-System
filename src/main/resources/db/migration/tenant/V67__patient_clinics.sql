-- The clinics a patient attends: one row per patient per clinic (or
-- hospital), saying how they came to it, when and by whom, with the clinic's
-- paper file number when it has one.
--
-- Replaces two things that described the same fact separately:
-- patient_profiles.registered_facility_id ("registered at") and
-- patient_file_numbers (one file number per patient per clinic). A patient
-- registered at Clinic A who is now seen at Clinic B gets a second row
-- (FROM_ANOTHER_CLINIC): the same patient and MPI, never a second record.
CREATE TABLE patient_clinics (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    patient_id UUID NOT NULL REFERENCES patients(id),
    facility_id UUID NOT NULL REFERENCES facilities(id),
    -- Stored upper-cased, so uniqueness and lookups are case-insensitive.
    file_number VARCHAR(20) CHECK (file_number ~ '^[A-Z0-9/-]{1,20}$'),
    how_joined VARCHAR(20) NOT NULL CHECK (how_joined IN ('REGISTERED_HERE', 'FROM_ANOTHER_CLINIC')),
    joined_at TIMESTAMPTZ NOT NULL,
    joined_by_user_id UUID,
    CONSTRAINT uq_patient_clinics_patient_facility UNIQUE (patient_id, facility_id)
);
-- A file number belongs to one patient within a clinic.
CREATE UNIQUE INDEX uq_patient_clinics_file_number ON patient_clinics (facility_id, file_number)
    WHERE file_number IS NOT NULL;
-- Finding a patient by file number across every clinic.
CREATE INDEX idx_patient_clinics_file_number ON patient_clinics (file_number) WHERE file_number IS NOT NULL;
-- A patient is first registered at one clinic only.
CREATE UNIQUE INDEX uq_patient_clinics_registered_here ON patient_clinics (patient_id)
    WHERE how_joined = 'REGISTERED_HERE';

-- Where each patient was registered, with that clinic's file number if any...
INSERT INTO patient_clinics (patient_id, facility_id, file_number, how_joined, joined_at, joined_by_user_id)
SELECT pp.patient_id, pp.registered_facility_id, UPPER(fn.file_number), 'REGISTERED_HERE', p.created_at,
       p.registered_by_user_id
FROM patient_profiles pp
JOIN patients p ON p.id = pp.patient_id
LEFT JOIN patient_file_numbers fn ON fn.patient_id = pp.patient_id AND fn.facility_id = pp.registered_facility_id
WHERE pp.registered_facility_id IS NOT NULL;

-- ...and every other clinic that holds a file for them.
INSERT INTO patient_clinics (patient_id, facility_id, file_number, how_joined, joined_at, joined_by_user_id)
SELECT fn.patient_id, fn.facility_id, UPPER(fn.file_number), 'FROM_ANOTHER_CLINIC', fn.created_at,
       fn.created_by_user_id
FROM patient_file_numbers fn
WHERE NOT EXISTS (SELECT 1 FROM patient_clinics c WHERE c.patient_id = fn.patient_id AND c.facility_id = fn.facility_id);

DROP TABLE patient_file_numbers;
ALTER TABLE patient_profiles DROP COLUMN registered_facility_id;
