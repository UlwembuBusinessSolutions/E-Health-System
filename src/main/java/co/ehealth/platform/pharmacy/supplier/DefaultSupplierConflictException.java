package co.ehealth.platform.pharmacy.supplier;

// The clinic already has another default supplier: the screen asks before
// replacing it (Tshwane's "Override Default Supplier?").
public class DefaultSupplierConflictException extends RuntimeException {

    public DefaultSupplierConflictException(String message) {
        super(message);
    }
}
