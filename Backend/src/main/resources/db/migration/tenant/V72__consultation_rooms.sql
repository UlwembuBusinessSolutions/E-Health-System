-- Consultation rooms (Settings -> Consultation rooms), as in the City of
-- Tshwane's system. Each clinic or hospital has its own rooms. On Add New
-- Visit, a patient sent straight to consultation (vital location
-- "Consultation") is given a room at that clinic. A room is switched off
-- rather than deleted, so visits keep pointing at it.

CREATE TABLE consultation_rooms (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    facility_id UUID NOT NULL REFERENCES facilities (id),
    name VARCHAR(80) NOT NULL,
    description VARCHAR(200),
    sort_order INT NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE UNIQUE INDEX uq_consultation_rooms_name ON consultation_rooms (facility_id, lower(name));

ALTER TABLE visits
    ADD COLUMN consultation_room_id UUID REFERENCES consultation_rooms (id),
    -- Only a patient going straight to consultation is given a room.
    ADD CONSTRAINT chk_visits_consultation_room CHECK (consultation_room_id IS NULL OR first_stop = 'CONSULTATION');
