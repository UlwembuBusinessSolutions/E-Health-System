-- Dispensing order (Tshwane Dispensing/order), Return Prescription and the
-- Follow Up Visit Date booked while prescribing.

-- The follow-up visit booked with a prescription is an ordinary appointment
-- at the clinic, so it shows in the clinic's diary and under the patient; it
-- remembers which prescription booked it and why the patient comes back.
ALTER TABLE appointments ADD COLUMN prescription_id UUID REFERENCES prescriptions(id);
ALTER TABLE appointments ADD COLUMN reason VARCHAR(60);
CREATE INDEX idx_appointments_patient ON appointments(patient_id, appointment_date);

ALTER TABLE prescriptions ADD COLUMN follow_up_appointment_id UUID REFERENCES appointments(id);

-- Return Prescription: the pharmacy sends the patient back to the clinic
-- (wrong medicine, needs changing) before anything is dispensed. The
-- prescription leaves the dispensing list; the clinic writes a new one.
ALTER TABLE prescriptions ADD COLUMN returned_at TIMESTAMPTZ;
ALTER TABLE prescriptions ADD COLUMN returned_by UUID;
ALTER TABLE prescriptions ADD COLUMN return_note VARCHAR(1000);
ALTER TABLE prescriptions ADD CONSTRAINT chk_prescriptions_return
    CHECK ((returned_at IS NULL) = (return_note IS NULL));

-- Not dispensed (ND) lines carry the pharmacist's reason in the existing
-- out-of-stock record; the dispensing order itself is a collection row.
