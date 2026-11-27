ALTER TABLE visits
    ADD COLUMN sms_mobile_number VARCHAR(16),
    ADD COLUMN sms_status VARCHAR(24) CHECK (sms_status IN
        ('PENDING', 'SENT', 'NOT_CONFIGURED', 'NO_MOBILE_NUMBER', 'INVALID_MOBILE_NUMBER', 'FAILED')),
    ADD COLUMN sms_attempted_at TIMESTAMPTZ;
