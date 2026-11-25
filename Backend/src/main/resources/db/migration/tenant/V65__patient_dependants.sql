-- Patient Registration -> Dependants, as in the City of Tshwane's form: the
-- people who depend on the patient (often on their medical aid), each with
-- their relationship and medical aid dependant code.
--
-- The date of birth is kept, not an age, so the age stays right in later
-- years: it comes from the dependant's SA ID number when they have one;
-- otherwise from the age given at the desk (date_of_birth_estimated).
CREATE TABLE patient_dependants (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    patient_id UUID NOT NULL REFERENCES patients(id),
    first_name VARCHAR(100) NOT NULL,
    last_name VARCHAR(100) NOT NULL,
    id_number VARCHAR(13) CHECK (id_number ~ '^[0-9]{13}$'),
    date_of_birth DATE,
    date_of_birth_estimated BOOLEAN NOT NULL DEFAULT FALSE,
    relationship VARCHAR(20) NOT NULL
        CHECK (relationship IN ('CHILD', 'SPOUSE', 'PARENT', 'SIBLING', 'GRANDCHILD', 'GRANDPARENT', 'NIECE',
                                'NEPHEW', 'AUNT', 'UNCLE', 'CHILD_IN_LAW', 'PARENT_IN_LAW', 'LEGAL_WARD', 'FRIEND',
                                'OTHER')),
    relationship_other VARCHAR(60),
    dependant_code VARCHAR(3) CHECK (dependant_code ~ '^[0-9]{1,3}$'),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_by_user_id UUID,
    CHECK (relationship <> 'OTHER' OR relationship_other IS NOT NULL)
);
CREATE INDEX idx_patient_dependants_patient ON patient_dependants (patient_id);
-- A dependant code identifies one dependant on the patient's medical aid.
CREATE UNIQUE INDEX uq_patient_dependants_code ON patient_dependants (patient_id, dependant_code)
    WHERE dependant_code IS NOT NULL;
