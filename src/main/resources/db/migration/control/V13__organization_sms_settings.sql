-- SMSFlow credentials are organization-specific; the client secret is AES-GCM encrypted.
ALTER TABLE control.organizations ADD COLUMN sms_settings JSONB NOT NULL DEFAULT '{}';
