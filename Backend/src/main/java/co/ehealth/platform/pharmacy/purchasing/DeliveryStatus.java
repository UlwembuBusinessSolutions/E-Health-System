package co.ehealth.platform.pharmacy.purchasing;

// How much of a posted order has arrived. Receiving against an order (GRN)
// moves it on; until an order is posted nothing is due.
public enum DeliveryStatus {
    NOT_DUE,
    AWAITING,
    PART_RECEIVED,
    RECEIVED,
    CLOSED_SHORT
}
