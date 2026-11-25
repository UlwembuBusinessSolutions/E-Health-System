-- Patient Registration, matching the City of Tshwane's employment details:
-- a Casual employment status, and the employer's email and full workplace
-- address (country, province, city, suburb, area code; the street is
-- work_address from V63).
ALTER TABLE patient_profiles
    DROP CONSTRAINT patient_profiles_employment_status_check,
    ADD CONSTRAINT patient_profiles_employment_status_check
        CHECK (employment_status IN ('EMPLOYED', 'SELF_EMPLOYED', 'CASUAL', 'UNEMPLOYED', 'STUDENT', 'PENSIONER',
                                     'OTHER')),
    ADD COLUMN employer_email VARCHAR(150),
    ADD COLUMN employer_country VARCHAR(2) CHECK (employer_country ~ '^[A-Z]{2}$'),
    ADD COLUMN employer_province VARCHAR(60),
    ADD COLUMN employer_city VARCHAR(100),
    ADD COLUMN employer_suburb VARCHAR(100),
    ADD COLUMN employer_postal_code VARCHAR(10);

-- Countries are kept as ISO 3166-1 codes (ZA, ZW, ...) from now on, so a
-- renamed country (Swaziland -> Eswatini) keeps its records. V63's names were
-- only ever South Africa or a Southern African country.
UPDATE patient_profiles
SET citizenship_country = CASE citizenship_country
    WHEN 'South Africa' THEN 'ZA'
    WHEN 'Angola' THEN 'AO'
    WHEN 'Botswana' THEN 'BW'
    WHEN 'Comoros' THEN 'KM'
    WHEN 'Democratic Republic of the Congo' THEN 'CD'
    WHEN 'Eswatini' THEN 'SZ'
    WHEN 'Lesotho' THEN 'LS'
    WHEN 'Madagascar' THEN 'MG'
    WHEN 'Malawi' THEN 'MW'
    WHEN 'Mauritius' THEN 'MU'
    WHEN 'Mozambique' THEN 'MZ'
    WHEN 'Namibia' THEN 'NA'
    WHEN 'Seychelles' THEN 'SC'
    WHEN 'Tanzania' THEN 'TZ'
    WHEN 'Zambia' THEN 'ZM'
    WHEN 'Zimbabwe' THEN 'ZW'
    END
WHERE citizenship_country IS NOT NULL;

ALTER TABLE patient_profiles
    ALTER COLUMN citizenship_country TYPE VARCHAR(2),
    ADD CONSTRAINT patient_profiles_citizenship_country_check CHECK (citizenship_country ~ '^[A-Z]{2}$');
