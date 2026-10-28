package co.ehealth.platform.biometrics;

// A capture that can't be saved as sent. The message is shown to the operator.
public class FingerprintValidationException extends RuntimeException {

    public FingerprintValidationException(String message) {
        super(message);
    }
}
