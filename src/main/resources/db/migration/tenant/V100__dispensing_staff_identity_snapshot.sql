-- Preserve the dispenser's identity as it was when the prescription item was
-- completed. User profile and role changes must not rewrite historical records.
ALTER TABLE dispensing_records
    ADD COLUMN dispensed_by_name VARCHAR(200),
    ADD COLUMN dispensed_by_role VARCHAR(100),
    ADD COLUMN dispensed_by_sapc_number VARCHAR(30);

ALTER TABLE pharmacy_dispense_allocations
    ADD COLUMN dispensed_by_name VARCHAR(200),
    ADD COLUMN dispensed_by_role VARCHAR(100),
    ADD COLUMN dispensed_by_sapc_number VARCHAR(30);

UPDATE dispensing_records dr
SET dispensed_by_name = concat_ws(' ', u.first_name, u.last_name),
    dispensed_by_role = (SELECT r.name FROM user_roles ur JOIN roles r ON r.id = ur.role_id
                         WHERE ur.user_id = dr.dispensed_by_user_id ORDER BY r.name LIMIT 1),
    dispensed_by_sapc_number = u.sapc_number
FROM users u
WHERE u.id = dr.dispensed_by_user_id;

UPDATE pharmacy_dispense_allocations da
SET dispensed_by_name = concat_ws(' ', u.first_name, u.last_name),
    dispensed_by_role = (SELECT r.name FROM user_roles ur JOIN roles r ON r.id = ur.role_id
                         WHERE ur.user_id = da.dispensed_by ORDER BY r.name LIMIT 1),
    dispensed_by_sapc_number = u.sapc_number
FROM users u
WHERE u.id = da.dispensed_by;

UPDATE dispensing_records SET dispensed_by_name = 'Unknown' WHERE dispensed_by_name IS NULL;
ALTER TABLE dispensing_records ALTER COLUMN dispensed_by_name SET NOT NULL;
UPDATE pharmacy_dispense_allocations SET dispensed_by_name = 'Unknown' WHERE dispensed_by_name IS NULL;
ALTER TABLE pharmacy_dispense_allocations ALTER COLUMN dispensed_by_name SET NOT NULL;
