package co.ehealth.platform.biometrics;

public class StaffMemberNotFoundException extends RuntimeException {

    public StaffMemberNotFoundException() {
        super("Staff member not found");
    }
}
