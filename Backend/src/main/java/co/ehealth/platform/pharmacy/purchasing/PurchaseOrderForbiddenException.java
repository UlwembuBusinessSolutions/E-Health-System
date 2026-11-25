package co.ehealth.platform.pharmacy.purchasing;

// The person may see the order but not do this to it, for example change a
// draft someone else raised (403).
public class PurchaseOrderForbiddenException extends RuntimeException {
    public PurchaseOrderForbiddenException(String message) {
        super(message);
    }
}
