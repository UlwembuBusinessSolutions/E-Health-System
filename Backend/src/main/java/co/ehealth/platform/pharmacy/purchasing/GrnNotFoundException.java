package co.ehealth.platform.pharmacy.purchasing;

// No GRN (a receipt against a purchase order) with that id (404).
public class GrnNotFoundException extends RuntimeException {
    public GrnNotFoundException() {
        super("That GRN doesn't exist.");
    }
}
