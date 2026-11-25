package co.ehealth.platform.pharmacy.catalogue;

// The product was saved by someone else after this person opened it, so
// saving now would quietly undo their changes. Mapped to 409.
public class StaleProductException extends RuntimeException {
    public StaleProductException() {
        super("Someone else changed this product while you were editing it. Reload it to see their changes, then make yours again.");
    }
}
