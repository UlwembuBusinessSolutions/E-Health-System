-- Keep the age-based head-circumference finding with the measurement so
-- historical views and printouts show what was determined at capture time.
ALTER TABLE triage_assessments
    ADD COLUMN head_circumference_finding VARCHAR(20)
        CHECK (head_circumference_finding IN ('NORMAL_SIZE', 'ABNORMAL_SIZE'));
