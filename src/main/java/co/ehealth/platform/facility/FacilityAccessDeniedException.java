package co.ehealth.platform.facility;

// The signed-in person doesn't work at the facility they tried to act for (403).
public class FacilityAccessDeniedException extends RuntimeException {
    public FacilityAccessDeniedException() {
        super("You can only work with the clinics you're assigned to. Ask an administrator to add this clinic to your profile.");
    }
}
