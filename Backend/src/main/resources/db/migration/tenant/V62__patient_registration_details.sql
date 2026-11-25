-- Patient Registration -> Add New Patient (modelled on the City of Tshwane
-- e-health registration form). The core patients row is left exactly as it
-- is (login, offline sync and cross-organisation migration all read it);
-- what registration captures on top of it lives here.

-- 1. The rest of the demographic picture, one row per patient. Every column
--    is optional: older records and self-registered patients have none.
--    Edits after registration are recorded in patient_field_history like
--    edits to the core fields.
CREATE TABLE patient_profiles (
    patient_id UUID PRIMARY KEY REFERENCES patients(id),
    title VARCHAR(10) CHECK (title IN ('MR', 'MRS', 'MS', 'MISS', 'DR', 'PROF')),
    marital_status VARCHAR(20)
        CHECK (marital_status IN ('SINGLE', 'MARRIED', 'COHABITING', 'SEPARATED', 'DIVORCED', 'WIDOWED', 'UNKNOWN')),
    home_language VARCHAR(30),
    religion VARCHAR(40),
    -- Stats SA "population group" (Black African, Coloured, Indian/Asian, White, Other).
    population_group VARCHAR(20)
        CHECK (population_group IN ('BLACK_AFRICAN', 'COLOURED', 'INDIAN_ASIAN', 'WHITE', 'OTHER', 'UNKNOWN')),
    alternative_contact_number VARCHAR(20),
    suburb VARCHAR(100),
    city VARCHAR(100),
    province VARCHAR(30)
        CHECK (province IN ('EASTERN_CAPE', 'FREE_STATE', 'GAUTENG', 'KWAZULU_NATAL', 'LIMPOPO', 'MPUMALANGA',
                            'NORTHERN_CAPE', 'NORTH_WEST', 'WESTERN_CAPE')),
    postal_code VARCHAR(10),
    ward VARCHAR(20),
    employment_status VARCHAR(20)
        CHECK (employment_status IN ('EMPLOYED', 'SELF_EMPLOYED', 'UNEMPLOYED', 'STUDENT', 'PENSIONER', 'OTHER')),
    employer_name VARCHAR(150),
    occupation VARCHAR(100),
    work_contact_number VARCHAR(20),
    -- The clinic where the patient was registered.
    registered_facility_id UUID REFERENCES facilities(id),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_by_user_id UUID
);

-- 2. Next of kin (adults; children also have patient_guardians).
CREATE TABLE patient_next_of_kin (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    patient_id UUID NOT NULL REFERENCES patients(id),
    first_name VARCHAR(100) NOT NULL,
    last_name VARCHAR(100) NOT NULL,
    relationship VARCHAR(30) NOT NULL
        CHECK (relationship IN ('SPOUSE', 'PARTNER', 'PARENT', 'CHILD', 'SIBLING', 'GRANDPARENT', 'RELATIVE',
                                'FRIEND', 'OTHER')),
    contact_number VARCHAR(20) NOT NULL,
    address VARCHAR(300),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_by_user_id UUID
);
CREATE INDEX idx_patient_next_of_kin_patient ON patient_next_of_kin (patient_id);

-- 3. The paper file number a clinic keeps for the patient. One per patient per
--    clinic: a patient registered at one clinic who is seen at another gets a
--    second file number there. Unique within a clinic.
CREATE TABLE patient_file_numbers (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    patient_id UUID NOT NULL REFERENCES patients(id),
    facility_id UUID NOT NULL REFERENCES facilities(id),
    file_number VARCHAR(20) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_by_user_id UUID,
    CONSTRAINT uq_patient_file_numbers_facility_number UNIQUE (facility_id, file_number),
    CONSTRAINT uq_patient_file_numbers_patient_facility UNIQUE (patient_id, facility_id)
);
CREATE INDEX idx_patient_file_numbers_number ON patient_file_numbers (file_number);

-- 4. A walk-in may come only to collect medicine. Their token waits to
--    register like any walk-in, and moves to the pharmacy once they are
--    registered (QueueService.completeRegistration()).
ALTER TABLE queue_token_intakes ADD COLUMN to_pharmacy BOOLEAN NOT NULL DEFAULT FALSE;
