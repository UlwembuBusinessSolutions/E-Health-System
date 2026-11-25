package co.ehealth.platform.patient;

// patient_profiles.employment_status (V62, CASUAL from V64). The form first
// asks "Is the patient employed?": yes is EMPLOYED, SELF_EMPLOYED or CASUAL
// (and opens the employer details), no is one of the others.
public enum EmploymentStatus {
    EMPLOYED,
    SELF_EMPLOYED,
    CASUAL,
    UNEMPLOYED,
    STUDENT,
    PENSIONER,
    OTHER;

    public boolean isEmployed() {
        return this == EMPLOYED || this == SELF_EMPLOYED || this == CASUAL;
    }
}
