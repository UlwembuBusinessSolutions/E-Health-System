-- Patient Care -> Consultation: signing the visit's consultation notes.
--
-- A clinician with a professional registration (SANC or HPCSA) signs what is
-- recorded on the visit's sub-forms at that moment. The signature lists the
-- exact version of every sub-form it covers, so it always says what was
-- signed even after later changes. Several clinicians can sign the same visit
-- (a nurse, then the doctor). Never changed or removed.
CREATE TABLE consultation_signatures (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    visit_id UUID NOT NULL REFERENCES visits (id),
    signed_by_user_id UUID NOT NULL REFERENCES users (id),
    -- The signer's name, designation and registration numbers as they were
    -- when signing (they can change on the staff record later).
    signer_name VARCHAR(200) NOT NULL,
    designation VARCHAR(100),
    sanc_number VARCHAR(50),
    hpcsa_number VARCHAR(50),
    -- [{sectionCode, version}] for every sub-form signed.
    sections JSONB NOT NULL,
    -- SHA-256 of the signed summaries, to show they weren't altered afterwards.
    content_hash VARCHAR(64) NOT NULL,
    signed_at TIMESTAMPTZ NOT NULL
);
CREATE INDEX idx_consultation_signatures_visit ON consultation_signatures (visit_id, signed_at);

-- A change to a sub-form after it was signed needs a reason, kept with the version.
ALTER TABLE consultation_section_versions ADD COLUMN change_reason VARCHAR(500);
