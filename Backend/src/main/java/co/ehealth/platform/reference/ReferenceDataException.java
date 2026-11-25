package co.ehealth.platform.reference;

// Reference data (conditions, diagnoses, medicine links, allergies, imports):
// what was sent can't be saved; the message says what to fix (400).
public class ReferenceDataException extends RuntimeException {

    public ReferenceDataException(String message) {
        super(message);
    }
}
