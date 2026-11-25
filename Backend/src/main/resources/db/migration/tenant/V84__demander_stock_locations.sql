-- A demander (ward, room, sub-pharmacy) holds its own stock once a
-- requisition is issued to it, as on Tshwane, where the Stock Movement
-- ledger shows Store and Demander locations side by side.
--
-- Every existing location is a clinic STORE. A DEMANDER location belongs to
-- exactly one demander and is created the first time stock is issued to it.
-- Stock screens, the reorder sheet and dispensing read STORE locations only,
-- so stock that has gone to a ward is never counted or dispensed as the
-- pharmacy's own.

ALTER TABLE pharmacy_stock_locations
    ADD COLUMN kind VARCHAR(20) NOT NULL DEFAULT 'STORE',
    ADD COLUMN demander_id UUID REFERENCES pharmacy_demanders(id);

ALTER TABLE pharmacy_stock_locations
    ADD CONSTRAINT pharmacy_stock_locations_kind_check CHECK (kind IN ('STORE', 'DEMANDER')),
    ADD CONSTRAINT pharmacy_stock_locations_demander_check CHECK ((kind = 'DEMANDER') = (demander_id IS NOT NULL));

CREATE UNIQUE INDEX uq_pharmacy_stock_locations_demander
    ON pharmacy_stock_locations (demander_id) WHERE demander_id IS NOT NULL;
