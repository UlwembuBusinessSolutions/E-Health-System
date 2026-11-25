-- Demanders (Pharmacy > Distributors > Demanders): the wards, outpatient
-- clinics, consultation rooms and sub-pharmacies of a clinic that
-- requisition stock from one of its stores, as Tshwane's Demanders screens
-- have them. Plus the clinic's cost centre accounts a demander is charged to,
-- and the products a demander may requisition with its own min / max.

-- A clinic's cost centre (budget) accounts.
CREATE TABLE pharmacy_cost_centres (
    id               UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    facility_id      UUID           NOT NULL REFERENCES facilities(id),
    account_number   VARCHAR(30)    NOT NULL,
    name             VARCHAR(150)   NOT NULL,
    account_type     VARCHAR(50),
    financial_year   VARCHAR(20),
    annual_budget    NUMERIC(14, 2),
    sub_programme    VARCHAR(150),
    active           BOOLEAN        NOT NULL DEFAULT TRUE,
    created_at       TIMESTAMPTZ    NOT NULL,
    updated_at       TIMESTAMPTZ    NOT NULL,
    CONSTRAINT ck_pharmacy_cost_centres_budget CHECK (annual_budget IS NULL OR annual_budget >= 0)
);
CREATE UNIQUE INDEX uq_pharmacy_cost_centres_number ON pharmacy_cost_centres (facility_id, LOWER(account_number));

-- Demander codes: DM0001, DM0002, ... handed out on save.
CREATE SEQUENCE pharmacy_demander_code_seq;

CREATE TABLE pharmacy_demanders (
    id                     UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    facility_id            UUID          NOT NULL REFERENCES facilities(id),
    code                   VARCHAR(20)   NOT NULL UNIQUE,
    unit_type              VARCHAR(20)   NOT NULL,
    name                   VARCHAR(200)  NOT NULL,
    description            VARCHAR(300),
    demander_type          VARCHAR(30),
    account_number         VARCHAR(50),
    authority              VARCHAR(30),
    level                  SMALLINT,
    store_location_id      UUID          NOT NULL REFERENCES pharmacy_stock_locations(id),
    bed_count              INTEGER,
    dispensing             BOOLEAN       NOT NULL DEFAULT FALSE,
    use_max                BOOLEAN       NOT NULL DEFAULT FALSE,
    contact_name           VARCHAR(150),
    phone                  VARCHAR(11),
    fax                    VARCHAR(11),
    email                  VARCHAR(200),
    service_beds           INTEGER,
    in_patients            INTEGER,
    out_patients           INTEGER,
    population             INTEGER,
    pp                     INTEGER,
    lt                     INTEGER,
    cost_centre_id         UUID          REFERENCES pharmacy_cost_centres(id),
    head_user_id           UUID          REFERENCES users(id),
    restrict_items         BOOLEAN       NOT NULL DEFAULT TRUE,
    allow_urgent           BOOLEAN       NOT NULL DEFAULT TRUE,
    require_authorisation  BOOLEAN       NOT NULL DEFAULT TRUE,
    transfers_between      BOOLEAN       NOT NULL DEFAULT FALSE,
    room_stock             BOOLEAN       NOT NULL DEFAULT FALSE,
    requisition_frequency  VARCHAR(20)   NOT NULL DEFAULT 'FORTNIGHTLY',
    requisition_day        VARCHAR(10)   NOT NULL DEFAULT 'TUESDAY',
    max_requisition_value  NUMERIC(14, 2) NOT NULL DEFAULT 50000,
    notes                  VARCHAR(2000),
    active                 BOOLEAN       NOT NULL DEFAULT TRUE,
    created_by             UUID          NOT NULL,
    created_at             TIMESTAMPTZ   NOT NULL,
    updated_at             TIMESTAMPTZ   NOT NULL,
    CONSTRAINT ck_pharmacy_demanders_unit_type CHECK (unit_type IN ('WARD', 'CLINIC', 'ROOM', 'SUB_PHARMACY')),
    CONSTRAINT ck_pharmacy_demanders_type CHECK (demander_type IS NULL OR demander_type IN ('REGIONAL_PHARMACY', 'INTERNAL')),
    CONSTRAINT ck_pharmacy_demanders_authority CHECK (authority IS NULL OR authority IN ('LOCAL_AUTHORITY', 'PROVINCIAL', 'NATIONAL', 'PRIVATE')),
    CONSTRAINT ck_pharmacy_demanders_level CHECK (level IS NULL OR level BETWEEN 1 AND 4),
    CONSTRAINT ck_pharmacy_demanders_frequency CHECK (requisition_frequency IN ('WEEKLY', 'FORTNIGHTLY', 'MONTHLY', 'ON_DEMAND')),
    CONSTRAINT ck_pharmacy_demanders_day CHECK (requisition_day IN ('MONDAY', 'TUESDAY', 'WEDNESDAY', 'THURSDAY', 'FRIDAY')),
    CONSTRAINT ck_pharmacy_demanders_counts CHECK (
        COALESCE(bed_count, 0) >= 0 AND COALESCE(service_beds, 0) >= 0 AND COALESCE(in_patients, 0) >= 0
        AND COALESCE(out_patients, 0) >= 0 AND COALESCE(population, 0) >= 0 AND COALESCE(pp, 0) >= 0
        AND COALESCE(lt, 0) >= 0 AND max_requisition_value >= 0)
);
CREATE INDEX idx_pharmacy_demanders_facility ON pharmacy_demanders (facility_id);
CREATE UNIQUE INDEX uq_pharmacy_demanders_name ON pharmacy_demanders (facility_id, LOWER(name));

-- IP addresses or ranges (CIDR) a doctor logs in from to have this
-- demander chosen for them.
CREATE TABLE pharmacy_demander_ip_ranges (
    demander_id  UUID        NOT NULL REFERENCES pharmacy_demanders(id),
    ip_range     VARCHAR(43) NOT NULL,
    PRIMARY KEY (demander_id, ip_range)
);

-- The products a demander may requisition (its authorised items), each with
-- the demander's own min and max.
CREATE TABLE pharmacy_demander_products (
    demander_id  UUID        NOT NULL REFERENCES pharmacy_demanders(id),
    product_id   UUID        NOT NULL REFERENCES pharmacy_products(id),
    min_quantity INTEGER,
    max_quantity INTEGER,
    created_at   TIMESTAMPTZ NOT NULL,
    updated_at   TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (demander_id, product_id),
    CONSTRAINT ck_pharmacy_demander_products_levels CHECK (
        COALESCE(min_quantity, 0) >= 0 AND COALESCE(max_quantity, 0) >= 0
        AND (min_quantity IS NULL OR max_quantity IS NULL OR min_quantity <= max_quantity))
);
CREATE INDEX idx_pharmacy_demander_products_product ON pharmacy_demander_products (product_id);
