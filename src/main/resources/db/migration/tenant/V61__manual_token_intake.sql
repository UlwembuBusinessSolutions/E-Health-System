-- Reception's manual token desk (Reception management -> Manual token).
--
-- 1. A walk-in who isn't registered yet gets a token before they have a
--    patient record, so a token can exist without a visit. visit_id stays
--    NULL while they wait in the "awaiting registration" lane and is set when
--    reception registers them (QueueService.completeRegistration()).
-- 2. Every token now carries the queue it waits in: its service stream and
--    whether it is a pharmacy token. Those decide the letter printed on the
--    ticket (A = acute, C = chronic, M = maternal & child, H = health
--    support, O = occupational health, P = pharmacy), and numbering restarts
--    daily per letter: A001, A002, C001, ...
--    The letter is stored, not recomputed, so a printed ticket never changes.

ALTER TABLE queue_tokens ALTER COLUMN visit_id DROP NOT NULL;

ALTER TABLE queue_tokens
    ADD COLUMN token_type VARCHAR(20) NOT NULL DEFAULT 'STANDARD',
    ADD COLUMN service_stream VARCHAR(30),
    ADD COLUMN token_prefix VARCHAR(2);

UPDATE queue_tokens qt SET token_type = 'PHARMACY'
FROM facilities f WHERE f.id = qt.facility_id AND f.type = 'PHARMACY';

UPDATE queue_tokens qt SET service_stream = v.service_stream
FROM visits v WHERE v.id = qt.visit_id;

UPDATE queue_tokens SET token_prefix = CASE
    WHEN token_type = 'PHARMACY' THEN 'P'
    WHEN service_stream = 'CHRONIC_CARE' THEN 'C'
    WHEN service_stream = 'MATERNAL_CHILD' THEN 'M'
    WHEN service_stream = 'HEALTH_SUPPORT' THEN 'H'
    WHEN service_stream = 'OCCUPATIONAL_HEALTH' THEN 'O'
    ELSE 'A' END;

ALTER TABLE queue_tokens
    ALTER COLUMN token_type DROP DEFAULT,
    ALTER COLUMN service_stream SET NOT NULL,
    ALTER COLUMN token_prefix SET NOT NULL,
    ADD CONSTRAINT chk_queue_tokens_type CHECK (token_type IN ('STANDARD', 'PHARMACY')),
    ADD CONSTRAINT chk_queue_tokens_priority CHECK (priority IN ('NORMAL', 'PRIORITY', 'EMERGENCY')),
    -- Only a standard token can be waiting for registration: a pharmacy
    -- token is for medicine collection, which needs a registered patient.
    ADD CONSTRAINT chk_queue_tokens_walk_in_standard CHECK (visit_id IS NOT NULL OR token_type = 'STANDARD');

CREATE INDEX idx_queue_tokens_facility_prefix_issued ON queue_tokens(facility_id, token_prefix, issued_at);

-- What reception captured at the manual token desk. One row per token issued
-- there (tokens issued automatically when a visit starts have none). Who
-- registered a walk-in, and when, lives in queue_token_events (REGISTERED);
-- which patient they became is the token's visit.
CREATE TABLE queue_token_intakes (
    token_id UUID PRIMARY KEY REFERENCES queue_tokens(id),
    visit_reason VARCHAR(30) NOT NULL
        CHECK (visit_reason IN ('NEW_PROBLEM', 'FOLLOW_UP', 'MEDICATION_COLLECTION', 'ROUTINE_VISIT')),
    walk_in BOOLEAN NOT NULL,
    walk_in_first_name VARCHAR(100),
    walk_in_last_name VARCHAR(100),
    walk_in_id_number VARCHAR(13),
    walk_in_date_of_birth DATE,
    walk_in_gender VARCHAR(10),
    sms_mobile_number VARCHAR(16),
    sms_status VARCHAR(20) CHECK (sms_status IN ('SENT', 'NOT_CONFIGURED', 'FAILED')),
    sms_attempted_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT chk_queue_token_intakes_walk_in_names
        CHECK (NOT walk_in OR (walk_in_first_name IS NOT NULL AND walk_in_last_name IS NOT NULL)),
    CONSTRAINT chk_queue_token_intakes_sms
        CHECK ((sms_mobile_number IS NULL) = (sms_status IS NULL))
);
