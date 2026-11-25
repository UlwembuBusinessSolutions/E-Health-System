package co.ehealth.platform.pharmacy.purchasing;

// A change the order's current state or contents don't allow (409).
public class InvalidPurchaseOrderException extends RuntimeException {
    public InvalidPurchaseOrderException(String message) {
        super(message);
    }
}
