package co.ehealth.platform.pharmacy.purchasing;

// Where an order is in its life. Delivery is tracked apart (DeliveryStatus):
// an order is posted once, then received in one or more deliveries.
public enum PurchaseOrderStatus {
    DRAFT,
    PENDING_APPROVAL,
    APPROVED,
    POSTED,
    DECLINED,
    CANCELLED;

    /** Stock on these orders is coming, so it counts as "on order". */
    public boolean isOnOrder() {
        return this == PENDING_APPROVAL || this == APPROVED || this == POSTED;
    }
}
