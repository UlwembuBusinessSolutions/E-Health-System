-- Suppliers, Tshwane style (Pharmacy > Distributors > Suppliers): the
-- company details, main contact, addresses, banking, notes, contact persons
-- and each clinic's default supplier. Additive only: suppliers added before
-- this keep working with these left blank, and the screens ask for the
-- required ones the next time they are edited.

ALTER TABLE pharmacy_suppliers
    ADD COLUMN facility_id          UUID REFERENCES facilities(id),
    ADD COLUMN code                 VARCHAR(30),
    ADD COLUMN short_name           VARCHAR(30),
    ADD COLUMN supplier_type        VARCHAR(20),
    ADD COLUMN contact_name         VARCHAR(150),
    ADD COLUMN fax                  VARCHAR(30),
    ADD COLUMN bank_name            VARCHAR(100),
    ADD COLUMN bank_branch          VARCHAR(20),
    ADD COLUMN bank_account_number  VARCHAR(30),
    ADD COLUMN bank_account_type    VARCHAR(50),
    ADD COLUMN edi_enabled          BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN notes                VARCHAR(2000),
    ADD CONSTRAINT ck_pharmacy_suppliers_type
        CHECK (supplier_type IS NULL OR supplier_type IN ('DEPOT', 'DIRECT', 'DDV', 'INTERNAL'));

-- The code is used in purchase order numbering, so it is unique whatever its
-- letter case.
CREATE UNIQUE INDEX uq_pharmacy_suppliers_code ON pharmacy_suppliers (LOWER(code)) WHERE code IS NOT NULL;
CREATE INDEX idx_pharmacy_suppliers_facility ON pharmacy_suppliers (facility_id);

-- General (postal), physical and payment address: at most one of each.
CREATE TABLE pharmacy_supplier_addresses (
    supplier_id  UUID         NOT NULL REFERENCES pharmacy_suppliers(id),
    kind         VARCHAR(10)  NOT NULL,
    street       VARCHAR(300),
    suburb       VARCHAR(100),
    city         VARCHAR(100),
    postal_code  VARCHAR(10),
    country      VARCHAR(100),
    PRIMARY KEY (supplier_id, kind),
    CONSTRAINT ck_pharmacy_supplier_addresses_kind CHECK (kind IN ('GENERAL', 'PHYSICAL', 'PAYMENT'))
);

-- The supplier's other contact persons (the main contact sits on the
-- supplier itself).
CREATE TABLE pharmacy_supplier_contacts (
    id           UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    supplier_id  UUID         NOT NULL REFERENCES pharmacy_suppliers(id),
    first_name   VARCHAR(100) NOT NULL,
    last_name    VARCHAR(100) NOT NULL,
    initials     VARCHAR(10),
    position     VARCHAR(100),
    cell_phone   VARCHAR(30),
    email        VARCHAR(200) NOT NULL,
    phone        VARCHAR(30)  NOT NULL,
    fax          VARCHAR(30),
    created_at   TIMESTAMPTZ  NOT NULL,
    updated_at   TIMESTAMPTZ  NOT NULL
);
CREATE INDEX idx_pharmacy_supplier_contacts_supplier ON pharmacy_supplier_contacts (supplier_id);

-- Each clinic's default supplier: one per clinic.
CREATE TABLE pharmacy_default_suppliers (
    facility_id  UUID        PRIMARY KEY REFERENCES facilities(id),
    supplier_id  UUID        NOT NULL REFERENCES pharmacy_suppliers(id),
    set_by       UUID        NOT NULL,
    set_at       TIMESTAMPTZ NOT NULL
);
CREATE INDEX idx_pharmacy_default_suppliers_supplier ON pharmacy_default_suppliers (supplier_id);
