-- Patient Registration -> Patients' Visits lists a clinic's visits by date and
-- reads each visit's whole journey (its transfer legs share the visit number):
-- index both lookups.
CREATE INDEX idx_visits_visit_number ON visits (visit_number);
CREATE INDEX idx_visits_facility_datetime ON visits (facility_id, visit_datetime DESC)
    WHERE transferred_from_visit_id IS NULL;
