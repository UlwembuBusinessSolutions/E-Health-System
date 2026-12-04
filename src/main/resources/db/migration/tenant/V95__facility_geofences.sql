ALTER TABLE facilities
    ADD COLUMN geofence_latitude NUMERIC(9, 6),
    ADD COLUMN geofence_longitude NUMERIC(9, 6),
    ADD COLUMN geofence_radius_meters INTEGER;

ALTER TABLE facilities
    ADD CONSTRAINT facilities_geofence_coordinates_pair CHECK (
        (geofence_latitude IS NULL AND geofence_longitude IS NULL AND geofence_radius_meters IS NULL)
        OR (geofence_latitude IS NOT NULL AND geofence_longitude IS NOT NULL
            AND geofence_radius_meters IS NOT NULL
            AND geofence_latitude BETWEEN -90 AND 90
            AND geofence_longitude BETWEEN -180 AND 180
            AND geofence_radius_meters BETWEEN 50 AND 50000)
    );
