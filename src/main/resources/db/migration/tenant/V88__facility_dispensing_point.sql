-- Where a facility's patients are dispensed. NULL: at the facility itself
-- (every clinic has its own pharmacy or medicine room, the usual case).
-- Otherwise the facility whose pharmacy dispenses for it.
--
-- Until now "Send to pharmacy" and pharmacy tickets always went to the
-- organisation's first active pharmacy facility. Facilities of an
-- organisation that has one keep exactly that, so nothing changes for them;
-- an organisation without one now dispenses at each clinic instead of failing.
ALTER TABLE facilities
    ADD COLUMN dispensing_facility_id UUID REFERENCES facilities (id),
    ADD CONSTRAINT ck_facilities_dispensing_not_self CHECK (dispensing_facility_id IS NULL OR dispensing_facility_id <> id);

UPDATE facilities f
SET dispensing_facility_id = (SELECT p.id FROM facilities p
                              WHERE p.type = 'PHARMACY' AND p.active
                              ORDER BY p.name, p.id LIMIT 1)
WHERE f.type <> 'PHARMACY'
  AND EXISTS (SELECT 1 FROM facilities p WHERE p.type = 'PHARMACY' AND p.active);
