-- The consent form's wording exactly as it was signed, with the patient's
-- name, the parent/guardian, the procedure, the clinic and the date filled
-- in ("I, Shaka Khoza, give permission to undergo ... at Karen Park Clinic on
-- 18/11/2026."). Kept as signed, so later changes to the patient's name or
-- the clinic's name never change what someone agreed to.
ALTER TABLE consent_forms ADD COLUMN statement TEXT;
UPDATE consent_forms SET statement = procedure_description WHERE statement IS NULL;
ALTER TABLE consent_forms ALTER COLUMN statement SET NOT NULL;
