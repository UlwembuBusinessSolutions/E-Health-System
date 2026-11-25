-- Clinical Services -> Patient Care -> Consultation: the consultation forms a
-- visit's classifications open (Tshwane's Outpatients "Consultation" tab),
-- what the clinician records on them, and every earlier version of it.
--
-- The forms and their sub-forms (sections) are defined in code
-- (classpath:clinical-forms/consultation, ConsultationFormCatalog); only the
-- link from a classification to its forms is data, so a clinic can rename a
-- reason or add one without breaking it.

-- Which forms a stream reason opens. sub_stream_id NULL: forms for the
-- stream itself (a stream without reasons). A classification that opens no
-- form for the patient's age and sex gets the general consultation form.
CREATE TABLE consultation_form_links (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    stream_code VARCHAR(30) NOT NULL REFERENCES service_streams (code),
    sub_stream_id UUID,
    form_code VARCHAR(60) NOT NULL,
    sort_order INTEGER NOT NULL DEFAULT 0,
    FOREIGN KEY (sub_stream_id, stream_code) REFERENCES service_sub_streams (id, stream_code) ON DELETE CASCADE
);
CREATE UNIQUE INDEX uq_consultation_form_links ON consultation_form_links
    (stream_code, COALESCE(sub_stream_id, '00000000-0000-0000-0000-000000000000'::uuid), form_code);

-- Tshwane's links, matched on the reasons' names (Settings -> Streams).
INSERT INTO consultation_form_links (stream_code, sub_stream_id, form_code, sort_order)
SELECT ss.stream_code, ss.id, l.form_code, l.sort_order
FROM service_sub_streams ss
JOIN (VALUES
    ('%minor ailment%', NULL, 'ADULT_MINOR_AILMENTS', 1),
    ('%minor ailment%', NULL, 'CHILD_YOUNG_INFANT', 2),
    ('%minor ailment%', NULL, 'CHILD_2M_TO_5Y', 3),
    ('%minor ailment%', NULL, 'CHILD_6_TO_15Y', 4),
    ('%confirmation of pregnancy%', NULL, 'CONFIRMATION_OF_PREGNANCY', 1),
    ('%universal test%', NULL, 'UNIVERSAL_TEST_AND_TREAT', 1),
    ('art', NULL, 'ADULT_ART_INITIATION', 1),
    ('art', NULL, 'ADULT_ART_FOLLOW_UP', 2),
    ('art', NULL, 'CHILD_ART_INITIATION', 3),
    ('art', NULL, 'CHILD_ART_FOLLOW_UP', 4),
    ('%tuberculosis%', NULL, 'TB_DS_INITIATION', 1),
    ('%tuberculosis%', NULL, 'TB_DS_FOLLOW_UP', 2),
    ('%tuberculosis%', NULL, 'TB_DR_INITIATION', 3),
    ('%tuberculosis%', NULL, 'TB_DR_FOLLOW_UP', 4),
    ('%tuberculosis%', NULL, 'TB_DS_RESULTS', 5),
    ('%tuberculosis%', NULL, 'TB_DR_RESULTS', 6),
    ('other', 'CHRONIC_CARE', 'NCD_MANAGEMENT', 1),
    ('%mental health%', NULL, 'MENTAL_HEALTH', 1),
    ('%asthma%', NULL, 'ASTHMA', 1),
    ('%hypertension%', NULL, 'HYPERTENSION', 1),
    ('%diabetes%', NULL, 'DIABETES_MELLITUS', 1),
    ('%epilepsy%', NULL, 'EPILEPSY', 1),
    ('%family planning%', NULL, 'FAMILY_PLANNING', 1),
    ('%reproductive health%', NULL, 'REPRODUCTIVE_HEALTH', 1),
    ('%immuni%', NULL, 'WELL_BABY', 1),
    ('%imci%', NULL, 'CHILD_YOUNG_INFANT', 1),
    ('%imci%', NULL, 'CHILD_2M_TO_5Y', 2),
    ('%imci%', NULL, 'CHILD_6_TO_15Y', 3),
    ('%ante%natal%', NULL, 'ANTENATAL_CARE', 1),
    ('%post%natal%', NULL, 'POSTNATAL_CARE', 1),
    ('%mother to child%', NULL, 'PMTCT', 1)
) AS l (name_pattern, only_stream, form_code, sort_order)
    ON lower(ss.name) LIKE l.name_pattern AND (l.only_stream IS NULL OR l.only_stream = ss.stream_code)
ON CONFLICT DO NOTHING;

-- What is currently recorded on a sub-form during a visit: one row per visit
-- and sub-form. A sub-form shared by several forms (an examination, the
-- progress notes) is recorded once for the visit, whichever form it was
-- opened from. Saving again replaces the answers here and adds a version to
-- consultation_section_versions, so nothing recorded is ever lost.
--
-- summary: the answers in words as they were recorded ({title, items:
-- [{label, value}]}), so the progress notes read the same even after a form's
-- definition changes. version: counts the saves; a save must name the version
-- it was based on, so two people can't overwrite each other unseen.
CREATE TABLE consultation_section_records (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    visit_id UUID NOT NULL REFERENCES visits (id),
    patient_id UUID NOT NULL REFERENCES patients (id),
    section_code VARCHAR(80) NOT NULL,
    form_code VARCHAR(60) NOT NULL,
    answers JSONB NOT NULL,
    summary JSONB NOT NULL,
    version INTEGER NOT NULL CHECK (version > 0),
    first_recorded_at TIMESTAMPTZ NOT NULL,
    recorded_by_user_id UUID NOT NULL REFERENCES users (id),
    recorded_at TIMESTAMPTZ NOT NULL,
    UNIQUE (visit_id, section_code)
);
CREATE INDEX idx_consultation_section_records_patient ON consultation_section_records (patient_id, recorded_at DESC);

-- Every save of a sub-form, never changed or removed.
CREATE TABLE consultation_section_versions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    record_id UUID NOT NULL REFERENCES consultation_section_records (id),
    version INTEGER NOT NULL CHECK (version > 0),
    form_code VARCHAR(60) NOT NULL,
    answers JSONB NOT NULL,
    summary JSONB NOT NULL,
    recorded_by_user_id UUID NOT NULL REFERENCES users (id),
    recorded_at TIMESTAMPTZ NOT NULL,
    UNIQUE (record_id, version)
);
