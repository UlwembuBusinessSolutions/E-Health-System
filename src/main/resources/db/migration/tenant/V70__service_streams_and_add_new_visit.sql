-- Patient Registration -> Add New Visit, as in the City of Tshwane's system.
--
-- 1. Streams are now settings, not code: an administrator can add a stream,
--    rename it, change its ticket letter or colour, and switch it off. Each
--    stream keeps a fixed code (the key visits and tokens store), so the five
--    streams that existed as code keep their codes and nothing already stored
--    has to be rewritten.
-- 2. Sub-streams ("Stream Classifications" in Tshwane), e.g. Chronic Care ->
--    Hypertension, also kept in settings.
-- 3. The visit records what Add New Visit asks: the sub-stream, who referred
--    the patient, where they go first (vitals room or straight to
--    consultation) and the PHC headcount age category on the day of the visit.

CREATE TABLE service_streams (
    code VARCHAR(30) PRIMARY KEY
        CHECK (code ~ '^[A-Z][A-Z0-9_]*$' AND code NOT IN ('REGISTRATION', 'PHARMACY')),
    name VARCHAR(80) NOT NULL,
    description VARCHAR(120),
    -- Printed on every ticket in this stream (A004). P is the pharmacy's.
    ticket_letter CHAR(1) NOT NULL CHECK (ticket_letter ~ '^[A-Z]$' AND ticket_letter <> 'P'),
    colour VARCHAR(7) NOT NULL CHECK (colour ~ '^#[0-9A-Fa-f]{6}$'),
    sort_order INT NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE UNIQUE INDEX uq_service_streams_name ON service_streams (lower(name));
-- Two streams in use can't share a ticket letter (the queue numbers tickets per letter).
CREATE UNIQUE INDEX uq_service_streams_active_letter ON service_streams (ticket_letter) WHERE active;

CREATE TABLE service_sub_streams (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    stream_code VARCHAR(30) NOT NULL REFERENCES service_streams (code),
    name VARCHAR(100) NOT NULL,
    sort_order INT NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    -- Lets a visit's (sub-stream, stream) pair be checked by a foreign key.
    UNIQUE (id, stream_code)
);

CREATE UNIQUE INDEX uq_service_sub_streams_name ON service_sub_streams (stream_code, lower(name));

INSERT INTO service_streams (code, name, description, ticket_letter, colour, sort_order) VALUES
    ('GENERAL', 'Acute Episodic Care', 'New illness or injury', 'A', '#2563EB', 1),
    ('CHRONIC_CARE', 'Chronic Care', 'Long-term conditions', 'C', '#7C3AED', 2),
    ('MATERNAL_CHILD', 'Maternal and Child Health Services', 'Antenatal, baby, child', 'M', '#DB2777', 3),
    ('HEALTH_SUPPORT', 'Health Support Services', 'Screening, counselling', 'H', '#059669', 4),
    ('OCCUPATIONAL_HEALTH', 'Occupational Health', 'Work-related care', 'O', '#D97706', 5);

-- Tshwane's stream classifications.
INSERT INTO service_sub_streams (stream_code, name, sort_order) VALUES
    ('GENERAL', 'Minor Ailments', 1),
    ('GENERAL', 'Confirmation of Pregnancy', 2),
    ('GENERAL', 'Universal Test and Treat', 3),
    ('CHRONIC_CARE', 'Hypertension', 1),
    ('CHRONIC_CARE', 'Diabetes Mellitus', 2),
    ('CHRONIC_CARE', 'ART', 3),
    ('CHRONIC_CARE', 'Tuberculosis', 4),
    ('CHRONIC_CARE', 'Asthma', 5),
    ('CHRONIC_CARE', 'Epilepsy', 6),
    ('CHRONIC_CARE', 'Mental Health', 7),
    ('CHRONIC_CARE', 'Other', 8),
    ('MATERNAL_CHILD', 'Ante-natal Care', 1),
    ('MATERNAL_CHILD', 'Post-natal Care', 2),
    ('MATERNAL_CHILD', 'Prevention of Mother to Child Transmission', 3),
    ('MATERNAL_CHILD', 'Family Planning', 4),
    ('MATERNAL_CHILD', 'Reproductive Health', 5),
    ('MATERNAL_CHILD', 'Integrated Management of Childhood Illness (IMCI)', 6),
    ('MATERNAL_CHILD', 'Expanded Programme on Immunisation (EPI)', 7);

ALTER TABLE visits
    ADD CONSTRAINT fk_visits_service_stream FOREIGN KEY (service_stream) REFERENCES service_streams (code);
ALTER TABLE queue_tokens
    ADD CONSTRAINT fk_queue_tokens_service_stream FOREIGN KEY (service_stream) REFERENCES service_streams (code);

ALTER TABLE visits
    ALTER COLUMN visit_type TYPE VARCHAR(30),
    ADD CONSTRAINT chk_visits_visit_type CHECK (visit_type IN ('NEW', 'FOLLOW_UP', 'EMERGENCY', 'ROUTINE_OUTPATIENT',
        'SPECIAL_OUTPATIENT', 'MEDICATION_COLLECTION', 'ONLINE_CONSULTATION')),
    ADD COLUMN sub_stream_id UUID,
    ADD COLUMN referred_by VARCHAR(40)
        CHECK (referred_by IN ('SELF', 'CLINIC', 'COMMUNITY_HEALTH_CENTRE', 'HOME_BASED_CARE', 'HOSPITAL', 'NGO',
            'EMTCT', 'PRIVATE_PRACTITIONER', 'TRADITIONAL_HEALTH_PRACTITIONER', 'VCT', 'OTHER')),
    ADD COLUMN first_stop VARCHAR(20) CHECK (first_stop IN ('VITALS', 'CONSULTATION')),
    ADD COLUMN patient_category VARCHAR(20)
        CHECK (patient_category IN ('UNDER_5', 'AGE_5_TO_9', 'AGE_10_TO_19', 'AGE_20_AND_OLDER')),
    -- The sub-stream must belong to the visit's stream.
    ADD CONSTRAINT fk_visits_sub_stream FOREIGN KEY (sub_stream_id, service_stream)
        REFERENCES service_sub_streams (id, stream_code);

-- The headcount category of every earlier visit, from the patient's age that day.
UPDATE visits v
SET patient_category = CASE
        WHEN date_part('year', age((v.visit_datetime AT TIME ZONE 'Africa/Johannesburg')::date, p.date_of_birth)) < 5 THEN 'UNDER_5'
        WHEN date_part('year', age((v.visit_datetime AT TIME ZONE 'Africa/Johannesburg')::date, p.date_of_birth)) < 10 THEN 'AGE_5_TO_9'
        WHEN date_part('year', age((v.visit_datetime AT TIME ZONE 'Africa/Johannesburg')::date, p.date_of_birth)) < 20 THEN 'AGE_10_TO_19'
        ELSE 'AGE_20_AND_OLDER'
    END
FROM patients p
WHERE p.id = v.patient_id AND p.date_of_birth IS NOT NULL;

-- Total visits and "visited in the last 5 days" read a patient's visits by date.
DROP INDEX idx_visits_patient;
CREATE INDEX idx_visits_patient_datetime ON visits (patient_id, visit_datetime DESC);

-- The patient's HPRS (Health Patient Registration System) number, shown on Add New Visit.
ALTER TABLE patient_profiles ADD COLUMN hprs_number VARCHAR(20);
