package co.ehealth.platform.patientcare;

// Patient Care can't save what was entered (no reason chosen for a stream, an
// unsigned consent form, an answer a form doesn't allow, ...). The message is
// written for the clinician.
public class InvalidPatientCareException extends RuntimeException {
    public InvalidPatientCareException(String message) {
        super(message);
    }
}
