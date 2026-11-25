package co.ehealth.platform.patient;

// Registration details that can't be saved (a file number already used at the
// clinic, a badly formed phone number, too many next of kin, ...). The
// message is written for the receptionist.
public class InvalidPatientDetailsException extends RuntimeException {
    public InvalidPatientDetailsException(String message) {
        super(message);
    }
}
