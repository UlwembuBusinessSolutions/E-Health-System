package co.ehealth.platform.facility;

// A facility's patients are dispensed at another facility that has since been
// closed, so "Send to pharmacy" and pharmacy tickets have nowhere to go until
// an organisation admin changes the setting (409).
public class DispensingFacilityUnavailableException extends RuntimeException {
    public DispensingFacilityUnavailableException(String message) {
        super(message);
    }
}
