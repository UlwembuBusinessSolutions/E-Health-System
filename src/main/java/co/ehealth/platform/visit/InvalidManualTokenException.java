package co.ehealth.platform.visit;

// Something reception entered at the manual token desk can't be used (bad
// mobile number, a walk-in who is in fact registered, a pharmacy token for
// someone not registered, ...). The message is written for the receptionist.
public class InvalidManualTokenException extends RuntimeException {
    public InvalidManualTokenException(String message) {
        super(message);
    }
}
