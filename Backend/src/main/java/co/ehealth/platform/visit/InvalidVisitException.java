package co.ehealth.platform.visit;

// Add New Visit can't open the visit as entered (an archived record, a
// sub-stream from another stream, a patient already waiting today, ...). The
// message is written for the receptionist.
public class InvalidVisitException extends RuntimeException {
    public InvalidVisitException(String message) {
        super(message);
    }
}
