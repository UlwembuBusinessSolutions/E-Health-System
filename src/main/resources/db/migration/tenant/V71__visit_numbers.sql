-- Every visit gets a visit number, as in the City of Tshwane's system:
-- VST + the date (YYMMDD) + the day's sequence, e.g. VST261117-03 is the third
-- visit opened in this organisation on 17 November 2026. A patient can visit
-- as often as they need; each visit gets its own number. A transfer (e.g. to
-- the pharmacy) is the same visit continuing, so its second leg keeps the
-- number of the visit it came from.

ALTER TABLE visits ADD COLUMN visit_number VARCHAR(20);

-- One row per day: the last sequence handed out (VisitRepository.nextVisitSequence).
CREATE TABLE visit_number_counters (
    day DATE PRIMARY KEY,
    last_number INT NOT NULL
);

-- Number the visits already on record, in the order they were opened each day.
CREATE TEMPORARY TABLE numbered_visits ON COMMIT DROP AS
SELECT id,
       (visit_datetime AT TIME ZONE 'Africa/Johannesburg')::date AS day,
       ROW_NUMBER() OVER (PARTITION BY (visit_datetime AT TIME ZONE 'Africa/Johannesburg')::date
                          ORDER BY visit_datetime, id) AS n
FROM visits
WHERE transferred_from_visit_id IS NULL;

UPDATE visits v
SET visit_number = 'VST' || to_char(nv.day, 'YYMMDD') || '-' || CASE WHEN nv.n < 10 THEN '0' ELSE '' END || nv.n
FROM numbered_visits nv
WHERE v.id = nv.id;

WITH RECURSIVE journey AS (
    SELECT id, visit_number FROM visits WHERE transferred_from_visit_id IS NULL
    UNION ALL
    SELECT v.id, j.visit_number FROM visits v JOIN journey j ON v.transferred_from_visit_id = j.id
)
UPDATE visits v SET visit_number = j.visit_number FROM journey j WHERE v.id = j.id AND v.visit_number IS NULL;

INSERT INTO visit_number_counters (day, last_number)
SELECT day, max(n) FROM numbered_visits GROUP BY day;

ALTER TABLE visits ALTER COLUMN visit_number SET NOT NULL;
-- Unique per visit; a transfer's legs share their visit's number.
CREATE UNIQUE INDEX uq_visits_visit_number ON visits (visit_number) WHERE transferred_from_visit_id IS NULL;
