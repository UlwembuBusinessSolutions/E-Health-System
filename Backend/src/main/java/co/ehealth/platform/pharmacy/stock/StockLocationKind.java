package co.ehealth.platform.pharmacy.stock;

// Who a stock location's stock belongs to. A STORE is the clinic's own
// stock: what the stock screens show, reorder counts and dispensing draws
// from. A DEMANDER location is a ward's or room's stock, filled by issuing
// requisitions (V84).
public enum StockLocationKind {
    STORE, DEMANDER
}
