-- Clinical Services -> Vitals, as in the City of Tshwane's system: the PHC
-- vitals a clinic takes (temperature, respiration, blood pressure, pulse,
-- urinalysis, glucose, weight, height, head circumference, MUAC, peak flow,
-- pregnancy test and weeks, HB, rhesus factor, notes and allergies).
--
-- The SATS emergency triage (TEWS score, triage colour, emergency signs,
-- AVPU, mobility, oxygen, pain, discriminators) is no longer captured. Readings
-- already taken that way stay on record unchanged and readable; `form` says
-- which kind a reading is, and only a triage reading carries a colour.

ALTER TABLE triage_assessments
    ADD COLUMN form VARCHAR(20) NOT NULL DEFAULT 'SATS_TRIAGE' CHECK (form IN ('SATS_TRIAGE', 'PHC_VITALS')),
    ALTER COLUMN scoring_profile DROP NOT NULL,
    ALTER COLUMN scoring_version DROP NOT NULL,
    ALTER COLUMN calculated_colour DROP NOT NULL,
    ALTER COLUMN final_colour DROP NOT NULL,
    ALTER COLUMN oxygen_support DROP DEFAULT,
    ALTER COLUMN oxygen_support DROP NOT NULL,
    ADD COLUMN head_circumference_cm DOUBLE PRECISION,
    ADD COLUMN muac_cm DOUBLE PRECISION,
    ADD COLUMN peak_flow_lpm DOUBLE PRECISION,
    ADD COLUMN pregnancy_weeks INT CHECK (pregnancy_weeks BETWEEN 1 AND 42),
    ADD COLUMN rhesus_factor VARCHAR(20) CHECK (rhesus_factor IN ('POSITIVE', 'NEGATIVE', 'NOT_DONE')),
    ADD COLUMN urine_urobilinogen VARCHAR(20),
    ADD COLUMN urine_bilirubin VARCHAR(20),
    ADD COLUMN urine_ph VARCHAR(20),
    ADD COLUMN urinalysis_note TEXT,
    ADD COLUMN vital_notes TEXT,
    ADD COLUMN allergy_status VARCHAR(20) CHECK (allergy_status IN ('UNKNOWN', 'NONE_KNOWN', 'KNOWN')),
    ADD COLUMN allergies TEXT,
    -- A triage reading always has its scoring; a PHC reading never does.
    ADD CONSTRAINT chk_triage_assessments_form_scoring CHECK (
        (form = 'SATS_TRIAGE' AND scoring_profile IS NOT NULL AND scoring_version IS NOT NULL
            AND calculated_colour IS NOT NULL AND final_colour IS NOT NULL AND oxygen_support IS NOT NULL)
        OR (form = 'PHC_VITALS' AND tews_score IS NULL AND calculated_colour IS NULL AND final_colour IS NULL));

-- The vitals room can now send a patient on to a consultation room, so a
-- visit's room is no longer only for patients who skipped vitals.
ALTER TABLE visits DROP CONSTRAINT chk_visits_consultation_room;
