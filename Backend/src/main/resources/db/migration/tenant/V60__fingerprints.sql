-- Fingerprints taken with a scanner plugged into the capturing PC (driven by
-- ScannerAgent/, a small program on that PC), for patients at registration and
-- staff at onboarding, recapturable later from either record.
--
-- Append-only: every sitting at the scanner is one capture session, and
-- nothing here is ever updated. A person's current fingerprints are derived,
-- per finger, from the most recent session that dealt with that finger
-- (FingerprintService.current()), so a recapture of one finger adds a small
-- session rather than overwriting anything, and the full history of who
-- captured what, when and where is the table itself.
--
-- A finger in a session is either captured (fingerprint_images) or recorded
-- as missing (fingerprint_finger_annotations, AMPUTATED / INJURED /
-- UNABLE_TO_CAPTURE), never both. LOW_QUALITY_ACCEPTED is the one annotation
-- that sits alongside an image: the operator kept a poor image after
-- retrying, and why.
CREATE TABLE fingerprint_capture_sessions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    subject_type VARCHAR(10) NOT NULL CHECK (subject_type IN ('PATIENT', 'STAFF')),
    -- patients.id or users.id, per subject_type; deliberately not a foreign
    -- key, since it points at one of two tables.
    subject_id UUID NOT NULL,
    -- Biometrics are special personal information (POPIA s26), so consent is
    -- part of every session. GUARDIAN = a parent or guardian consented for a
    -- patient who can't (a minor, say); staff always consent themselves.
    consent_given_by VARCHAR(10) NOT NULL CHECK (consent_given_by IN ('SUBJECT', 'GUARDIAN')),
    station_id VARCHAR(100) NOT NULL,
    device_model VARCHAR(200) NOT NULL,
    captured_by_user_id UUID NOT NULL REFERENCES users(id),
    captured_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_fingerprint_sessions_subject
    ON fingerprint_capture_sessions (subject_type, subject_id, captured_at DESC);

CREATE TABLE fingerprint_images (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    session_id UUID NOT NULL REFERENCES fingerprint_capture_sessions(id),
    finger_position VARCHAR(15) NOT NULL CHECK (finger_position IN (
        'RIGHT_THUMB', 'RIGHT_INDEX', 'RIGHT_MIDDLE', 'RIGHT_RING', 'RIGHT_LITTLE',
        'LEFT_THUMB', 'LEFT_INDEX', 'LEFT_MIDDLE', 'LEFT_RING', 'LEFT_LITTLE')),
    -- Which 4-4-2 placement (or single-finger recapture) produced it.
    capture_mode VARCHAR(12) NOT NULL CHECK (capture_mode IN ('RIGHT_FOUR', 'LEFT_FOUR', 'TWO_THUMBS', 'SINGLE')),
    -- NIST NFIQ 2 quality, 0 (unusable) .. 100, scored on the capturing PC.
    nfiq2_score SMALLINT NOT NULL CHECK (nfiq2_score BETWEEN 0 AND 100),
    -- Fake-finger detection outcome. A detected fake is refused outright, so
    -- it never gets this far.
    liveness VARCHAR(12) NOT NULL CHECK (liveness IN ('LIVE', 'NOT_CHECKED')),
    width_px INT NOT NULL CHECK (width_px > 0),
    height_px INT NOT NULL CHECK (height_px > 0),
    resolution_dpi SMALLINT NOT NULL CHECK (resolution_dpi IN (500, 1000)),
    -- The lossless 8-bit grayscale PNG, AES-256-GCM encrypted by this app
    -- before upload (FingerprintImageCipher). The key is random and says
    -- nothing about whose finger it is.
    s3_key VARCHAR(300) NOT NULL,
    UNIQUE (session_id, finger_position)
);

CREATE TABLE fingerprint_finger_annotations (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    session_id UUID NOT NULL REFERENCES fingerprint_capture_sessions(id),
    finger_position VARCHAR(15) NOT NULL CHECK (finger_position IN (
        'RIGHT_THUMB', 'RIGHT_INDEX', 'RIGHT_MIDDLE', 'RIGHT_RING', 'RIGHT_LITTLE',
        'LEFT_THUMB', 'LEFT_INDEX', 'LEFT_MIDDLE', 'LEFT_RING', 'LEFT_LITTLE')),
    annotation_type VARCHAR(25) NOT NULL CHECK (annotation_type IN (
        'AMPUTATED', 'INJURED', 'UNABLE_TO_CAPTURE', 'LOW_QUALITY_ACCEPTED')),
    -- Required for UNABLE_TO_CAPTURE and LOW_QUALITY_ACCEPTED (the operator
    -- has to say why), optional otherwise; enforced in FingerprintService.
    note VARCHAR(300),
    UNIQUE (session_id, finger_position)
);

CREATE INDEX idx_fingerprint_images_session ON fingerprint_images (session_id);
CREATE INDEX idx_fingerprint_annotations_session ON fingerprint_finger_annotations (session_id);
