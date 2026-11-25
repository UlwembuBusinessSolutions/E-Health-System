package co.ehealth.platform.patient;

// How a patient came to a clinic (patient_clinics.how_joined, V67/V68).
public enum ClinicJoinedHow {
    // Registered as a new patient at this clinic: their first clinic.
    REGISTERED_HERE,
    // Already registered elsewhere and added to this clinic on purpose
    // (Add New Patient -> "from another clinic", or the record's Clinics list).
    FROM_ANOTHER_CLINIC,
    // Added automatically when a visit was first opened for them here (a token
    // at the desk, "Start visit", a walk-in linked to their record, a transfer).
    FIRST_VISIT
}
