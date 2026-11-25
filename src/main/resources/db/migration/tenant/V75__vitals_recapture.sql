-- Vitals can be taken again later in the same visit: the patient has waited a
-- long time, their condition changed, or the doctor asked for a fresh set.
-- The earlier reading stays on record; the new one says why it was retaken.
-- (A correction of a wrong entry is different: it supersedes the reading.)

ALTER TABLE triage_assessments
    ADD COLUMN recapture_reason VARCHAR(30)
        CHECK (recapture_reason IN ('LONG_WAIT', 'CONDITION_CHANGED', 'CLINICIAN_REQUEST', 'OTHER'));
