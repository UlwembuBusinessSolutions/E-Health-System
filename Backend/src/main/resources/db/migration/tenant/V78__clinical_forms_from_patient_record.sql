-- A clinical form (First Visit) can also be updated from the patient record,
-- outside any visit: the answers describe the patient, not the visit. An
-- entry saved during a visit still records which one.
ALTER TABLE clinical_form_entries ALTER COLUMN visit_id DROP NOT NULL;
