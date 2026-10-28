package co.ehealth.platform.biometrics;

public class FingerprintImageNotFoundException extends RuntimeException {

    public FingerprintImageNotFoundException() {
        super("Fingerprint image not found");
    }
}
