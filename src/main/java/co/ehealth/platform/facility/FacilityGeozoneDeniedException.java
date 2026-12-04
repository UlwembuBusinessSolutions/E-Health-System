package co.ehealth.platform.facility;

public class FacilityGeozoneDeniedException extends RuntimeException {
    public FacilityGeozoneDeniedException() {
        super("This facility's location zone is not configured, or your device is outside its permitted radius. "
                + "Allow location access or ask an organization administrator to check the facility geozone.");
    }
}
