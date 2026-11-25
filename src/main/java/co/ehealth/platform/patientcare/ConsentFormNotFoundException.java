package co.ehealth.platform.patientcare;

public class ConsentFormNotFoundException extends RuntimeException {
    public ConsentFormNotFoundException() {
        super("Consent form not found");
    }
}
