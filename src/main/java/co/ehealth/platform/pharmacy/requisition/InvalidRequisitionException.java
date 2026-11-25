package co.ehealth.platform.pharmacy.requisition;

// 409: the requisition's status doesn't allow what was asked (approving one
// that was already decided, issuing more than is owed). The message says
// what to do instead.
public class InvalidRequisitionException extends RuntimeException {
    public InvalidRequisitionException(String message) {
        super(message);
    }
}
