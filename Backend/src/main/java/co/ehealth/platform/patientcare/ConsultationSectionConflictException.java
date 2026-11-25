package co.ehealth.platform.patientcare;

// Someone else saved the sub-form after it was opened: saving now would
// overwrite what they recorded without anyone seeing it (409).
public class ConsultationSectionConflictException extends RuntimeException {

    public ConsultationSectionConflictException(String message) {
        super(message);
    }
}
