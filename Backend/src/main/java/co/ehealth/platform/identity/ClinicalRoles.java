package co.ehealth.platform.identity;

import java.util.Set;

// The roles that may record clinical data about a patient (vitals, patient
// care). Deliberately not "anyone with queue access": Reception, Admin Staff
// and a Facility Manager can call the next token but must not chart.
public final class ClinicalRoles {

    public static final Set<String> NAMES =
            Set.of("Professional Nurse", "Doctor", "Clinician", "Occupational Health Practitioner");

    public static final String DENIED_MESSAGE =
            "Only clinical staff (nurse, doctor, clinician, or occupational health practitioner) may do this.";

    private ClinicalRoles() {
    }
}
