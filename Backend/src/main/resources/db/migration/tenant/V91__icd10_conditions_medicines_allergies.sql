-- System Settings -> ICD-10 (Add Conditions, Link Medicine) and Allergies,
-- replicating the City of Tshwane screens, to prepare Generate Prescription:
-- a diagnosis brings its guideline medicines, and an allergy warns about the
-- medicines it covers.

-- Conditions: the groups diagnoses are filed under ("INFECTIONS AND
-- RELATED", "SKIN"). Switched off rather than deleted, so old records keep it.
CREATE TABLE diagnosis_condition_groups (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    name       VARCHAR(150) NOT NULL,
    name_key   VARCHAR(150) NOT NULL UNIQUE,
    active     BOOLEAN NOT NULL DEFAULT TRUE,
    created_by UUID REFERENCES users (id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- A diagnosis belongs to one condition. The Standard Treatment Guideline
-- adds diagnoses without an ICD-10 code (source STG); an admin can add the
-- code later.
ALTER TABLE diagnoses ADD COLUMN condition_group_id UUID REFERENCES diagnosis_condition_groups (id);
ALTER TABLE diagnoses ADD COLUMN updated_at TIMESTAMPTZ;
ALTER TABLE diagnoses DROP CONSTRAINT IF EXISTS diagnoses_source_check;
ALTER TABLE diagnoses ADD CONSTRAINT diagnoses_source_check CHECK (source IN ('ICD10', 'CUSTOM', 'STG'));
CREATE INDEX idx_diagnoses_condition_group ON diagnoses (condition_group_id);

-- Link Medicine: the catalogue products a diagnosis is treated with. Only
-- Product Catalogue products can be linked. source: STG (from the guideline
-- import) or MANUAL (added on the screen). Removing a link deletes the row;
-- the audit log keeps who did it.
CREATE TABLE diagnosis_products (
    id           UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    diagnosis_id UUID NOT NULL REFERENCES diagnoses (id),
    product_id   UUID NOT NULL REFERENCES pharmacy_products (id),
    source       VARCHAR(10) NOT NULL CHECK (source IN ('STG', 'MANUAL')),
    created_by   UUID REFERENCES users (id),
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (diagnosis_id, product_id)
);
CREATE INDEX idx_diagnosis_products_product ON diagnosis_products (product_id);

-- Every medicine line of the Standard Treatment Guideline spreadsheet, kept
-- as written, so nothing in it is lost even when a line names a product the
-- catalogue doesn't have (yet). status: LINKED (matched a catalogue product
-- and linked), SUGGESTED (a close catalogue product was found; an admin
-- confirms it), UNMATCHED (no product; add it to the catalogue, then link),
-- IGNORED (an admin decided it isn't needed). line_key identifies the line
-- across re-imports, so a decision made once is kept.
CREATE TABLE stg_medicine_lines (
    id                   UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    line_key             VARCHAR(600) NOT NULL UNIQUE,
    sheet_row            INTEGER NOT NULL,
    condition_text       VARCHAR(150) NOT NULL,
    diagnosis_text       VARCHAR(200) NOT NULL,
    atc_code             VARCHAR(20),
    medication_text      VARCHAR(400) NOT NULL,
    diagnosis_id         UUID NOT NULL REFERENCES diagnoses (id),
    status               VARCHAR(10) NOT NULL CHECK (status IN ('LINKED', 'SUGGESTED', 'UNMATCHED', 'IGNORED')),
    product_id           UUID REFERENCES pharmacy_products (id),
    suggested_product_id UUID REFERENCES pharmacy_products (id),
    resolved_by          UUID REFERENCES users (id),
    resolved_at          TIMESTAMPTZ,
    imported_at          TIMESTAMPTZ NOT NULL,
    CHECK ((status = 'LINKED') = (product_id IS NOT NULL))
);
CREATE INDEX idx_stg_medicine_lines_status ON stg_medicine_lines (status);

-- Allergies: the allergy list clinicians choose from, by code (ATC codes:
-- "J01C" penicillins, "J01CA04" amoxicillin) and name. An allergy covers the
-- catalogue products whose ATC code starts with its code.
CREATE TABLE allergies (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    code       VARCHAR(20) NOT NULL,
    code_key   VARCHAR(20) NOT NULL UNIQUE,
    name       VARCHAR(300) NOT NULL,
    active     BOOLEAN NOT NULL DEFAULT TRUE,
    created_by UUID REFERENCES users (id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_allergies_name ON allergies (lower(name));

-- Each import of a spreadsheet: what came in and what happened to it.
CREATE TABLE reference_data_imports (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    kind        VARCHAR(20) NOT NULL CHECK (kind IN ('STG', 'ALLERGIES')),
    file_name   VARCHAR(255) NOT NULL,
    summary     JSONB NOT NULL,
    imported_by UUID NOT NULL REFERENCES users (id),
    imported_at TIMESTAMPTZ NOT NULL
);
