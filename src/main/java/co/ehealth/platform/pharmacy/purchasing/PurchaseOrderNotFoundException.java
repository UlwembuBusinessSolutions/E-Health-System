package co.ehealth.platform.pharmacy.purchasing;

public class PurchaseOrderNotFoundException extends RuntimeException {
    public PurchaseOrderNotFoundException() {
        super("That purchase order doesn't exist.");
    }
}
