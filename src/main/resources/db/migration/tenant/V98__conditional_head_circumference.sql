-- Record when head circumference is captured because of a clinical indication
-- outside the routine under-24-month age group.
ALTER TABLE triage_assessments
    ADD COLUMN head_circumference_clinically_indicated BOOLEAN NOT NULL DEFAULT FALSE;
