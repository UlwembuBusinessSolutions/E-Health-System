-- Clinical Services -> Patient Care: what the clinician records once the
-- patient is in the consultation room. Replicates the City of Tshwane's
-- "Add Patient Care" (Outpatients): the clinician, the visit's stream
-- classifications, consent forms and the first-visit forms.

-- The clinician seeing the patient on this visit (chosen on Patient Care).
ALTER TABLE visits ADD COLUMN clinician_user_id UUID REFERENCES users (id);

-- A visit's classifications: one row per stream and reason (the reasons are
-- the stream's sub-streams, Settings -> Streams). A visit can have several
-- streams, each with several reasons; a stream without sub-streams has one
-- row with no reason. They decide which consultation forms the visit gets.
CREATE TABLE visit_classifications (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    visit_id UUID NOT NULL REFERENCES visits (id),
    stream_code VARCHAR(30) NOT NULL REFERENCES service_streams (code),
    sub_stream_id UUID,
    added_by_user_id UUID NOT NULL REFERENCES users (id),
    added_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    FOREIGN KEY (sub_stream_id, stream_code) REFERENCES service_sub_streams (id, stream_code)
);
CREATE UNIQUE INDEX uq_visit_classifications ON visit_classifications
    (visit_id, stream_code, COALESCE(sub_stream_id, '00000000-0000-0000-0000-000000000000'::uuid));

-- A signed consent to, or refusal of, a test, treatment or procedure on a
-- visit. Never edited: a change of mind is a new form. The two signatures are
-- images in object storage (ConsentSignatureStorage), keyed by this row's id.
CREATE TABLE consent_forms (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    visit_id UUID NOT NULL REFERENCES visits (id),
    patient_id UUID NOT NULL REFERENCES patients (id),
    facility_id UUID NOT NULL REFERENCES facilities (id),
    decision VARCHAR(10) NOT NULL CHECK (decision IN ('CONSENT', 'REFUSAL')),
    procedure_description VARCHAR(500) NOT NULL,
    -- Who signed for the patient: the patient, or a parent/guardian (named).
    signed_by VARCHAR(10) NOT NULL CHECK (signed_by IN ('PATIENT', 'GUARDIAN')),
    guardian_name VARCHAR(200),
    -- Refusal only: which of the six statements the signer acknowledged.
    acknowledgements JSONB NOT NULL DEFAULT '[]'::jsonb,
    health_worker_user_id UUID NOT NULL REFERENCES users (id),
    signed_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CHECK ((signed_by = 'GUARDIAN') = (guardian_name IS NOT NULL))
);
CREATE INDEX idx_consent_forms_visit ON consent_forms (visit_id, signed_at);
CREATE INDEX idx_consent_forms_patient ON consent_forms (patient_id, signed_at DESC);

-- Answers to a clinical form (first-visit forms now; the consultation forms
-- later). The forms themselves are defined in code (ClinicalFormCatalog), so
-- adding one needs no migration. Append-only: saving a form again adds a row,
-- the newest row per patient and form is the current answer, and the earlier
-- rows are its history.
CREATE TABLE clinical_form_entries (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    patient_id UUID NOT NULL REFERENCES patients (id),
    visit_id UUID NOT NULL REFERENCES visits (id),
    form_code VARCHAR(60) NOT NULL,
    answers JSONB NOT NULL,
    recorded_by_user_id UUID NOT NULL REFERENCES users (id),
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_clinical_form_entries_patient ON clinical_form_entries (patient_id, form_code, recorded_at DESC);
