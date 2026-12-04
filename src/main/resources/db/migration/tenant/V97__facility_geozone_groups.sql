ALTER TABLE facilities ADD COLUMN geozone_code VARCHAR(60);

CREATE INDEX facilities_geozone_code_idx ON facilities (geozone_code) WHERE geozone_code IS NOT NULL;

CREATE TABLE user_geozones (
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    geozone_code VARCHAR(60) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, geozone_code)
);

CREATE INDEX user_geozones_code_idx ON user_geozones (geozone_code);
