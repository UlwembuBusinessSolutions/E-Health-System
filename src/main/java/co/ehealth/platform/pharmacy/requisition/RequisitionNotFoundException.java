package co.ehealth.platform.pharmacy.requisition;

public class RequisitionNotFoundException extends RuntimeException {
    public RequisitionNotFoundException() {
        super("That requisition no longer exists.");
    }
}
