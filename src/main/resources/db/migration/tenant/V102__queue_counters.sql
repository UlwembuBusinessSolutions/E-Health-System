CREATE TABLE queue_counters (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    facility_id UUID NOT NULL REFERENCES facilities(id),
    name VARCHAR(80) NOT NULL,
    active BOOLEAN NOT NULL DEFAULT true,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE UNIQUE INDEX uq_queue_counters_facility_name
    ON queue_counters (facility_id, lower(name));

INSERT INTO queue_counters (facility_id, name)
SELECT f.id, 'Counter ' || n.number
FROM facilities f
CROSS JOIN generate_series(1, 3) AS n(number)
WHERE f.active = true AND f.type IN ('CLINIC', 'HOSPITAL');

ALTER TABLE queue_tokens
    ADD COLUMN counter_id UUID REFERENCES queue_counters(id);

CREATE INDEX idx_queue_tokens_counter_status
    ON queue_tokens (counter_id, status);
