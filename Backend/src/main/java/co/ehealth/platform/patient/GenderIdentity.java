package co.ehealth.platform.patient;

// patient_profiles.gender_identity (V69): the patient's gender, asked of
// every patient. Separate from Patient.gender, their sex (from the SA ID
// number, or entered for a patient without one).
public enum GenderIdentity {
    MALE,
    FEMALE,
    NON_BINARY,
    OTHER,
    PREFER_NOT_TO_SAY
}
