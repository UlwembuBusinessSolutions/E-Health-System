package co.ehealth.platform.pharmacy.purchasing;

import co.ehealth.platform.pharmacy.stock.PharmacyValidationException;
import org.springframework.dao.DataIntegrityViolationException;

// Writes an order straight away, so a clash on its unique keys (two people
// saving the same voucher at the same moment, or a create retried while the
// first is still in flight) surfaces here with a message the person can act
// on, instead of as a generic conflict when the transaction commits.
final class PurchaseOrderWrites {

    private PurchaseOrderWrites() {
    }

    static PurchaseOrder saveNow(PurchaseOrderRepository repository, PurchaseOrder order) {
        try {
            return repository.saveAndFlush(order);
        } catch (DataIntegrityViolationException e) {
            String cause = String.valueOf(e.getMostSpecificCause().getMessage());
            if (cause.contains("uq_pharmacy_purchase_orders_voucher")) {
                throw new PharmacyValidationException("Voucher " + order.getVoucherNumber()
                        + " is already used on another order.");
            }
            if (cause.contains("uq_pharmacy_purchase_orders_request")) {
                throw new InvalidPurchaseOrderException(
                        "This order was saved a moment ago. Open the purchase order list to find it.");
            }
            throw e;
        }
    }
}
