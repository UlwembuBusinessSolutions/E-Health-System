-- Distributors, second pass:
--  * suppliers and demanders carry a version, so a save made over someone
--    else's change is refused instead of silently overwriting it;
--  * Tshwane's Settings > Accounts & Cost Centres: an account description,
--    and whether a clinic's demanders must have a cost centre.

ALTER TABLE pharmacy_suppliers ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE pharmacy_demanders ADD COLUMN version BIGINT NOT NULL DEFAULT 0;

ALTER TABLE pharmacy_cost_centres ADD COLUMN description VARCHAR(500);

-- Tshwane's "Requires Cost Center / Account" per clinic. A clinic without a
-- row requires one: Tshwane's default.
CREATE TABLE pharmacy_clinic_account_settings (
    facility_id           UUID        PRIMARY KEY REFERENCES facilities(id),
    requires_cost_centre  BOOLEAN     NOT NULL,
    updated_by            UUID        NOT NULL,
    updated_at            TIMESTAMPTZ NOT NULL
);
