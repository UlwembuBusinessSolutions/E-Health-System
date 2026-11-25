-- Product Catalogue, second pass after review.

-- Strengths and forms are now chosen from catalogue lists, whose names may
-- be up to 200 characters; the stock product keeps a copy of them.
ALTER TABLE pharmacy_products
    ALTER COLUMN strength TYPE VARCHAR(200),
    ALTER COLUMN dosage_form TYPE VARCHAR(200);

-- Tshwane's sub-lists carry more than a name: a bin location has a category
-- and a bin number, a form says whether it is injectable, a strength has its
-- units, and so on. The extra fields of each list are named in the Java enum
-- CatalogueList; their values live here, by field key.
ALTER TABLE pharmacy_catalogue_lookups
    ADD COLUMN attributes JSONB NOT NULL DEFAULT '{}'::jsonb;

-- Bin categories, as Tshwane has them, for the bin locations' category.
INSERT INTO pharmacy_catalogue_lookups (list_code, label, sort_order) VALUES
    ('BIN_CATEGORY', 'Bin Category - A', 1),
    ('BIN_CATEGORY', 'Bin Category - B', 2),
    ('BIN_CATEGORY', 'Bin Test', 3),
    ('BIN_CATEGORY', 'Pharma Category 1', 4),
    ('BIN_CATEGORY', 'Pharma Cat 2', 5),
    ('BIN_CATEGORY', 'Pharma Cat 3', 6),
    ('BIN_CATEGORY', 'Injectables', 7);

-- Cold chain follows from the storage temperature chosen, so it is a field
-- of that list rather than read from the wording of its name.
UPDATE pharmacy_catalogue_lookups SET attributes = '{"coldChain": "Yes"}'::jsonb
 WHERE list_code = 'STORAGE_TEMPERATURE' AND label IN ('Refrigerated (2-8 C)', 'Frozen (-20 C)');
UPDATE pharmacy_catalogue_lookups SET attributes = '{"coldChain": "No"}'::jsonb
 WHERE list_code = 'STORAGE_TEMPERATURE' AND label = 'Room Temperature (15-25 C)';

-- Forms given by injection; choosing one ticks the product's Injectable flag.
UPDATE pharmacy_catalogue_lookups SET attributes = '{"injectable": "Yes"}'::jsonb
 WHERE list_code = 'DOSAGE_FORM'
   AND lower(label) IN ('injection', 'infusion (parenteral)', 'syringe, prefilled', 'pen, prefilled', 'dental cartridge');
UPDATE pharmacy_catalogue_lookups SET attributes = '{"injectable": "No"}'::jsonb
 WHERE list_code = 'DOSAGE_FORM' AND attributes = '{}'::jsonb;
