package co.ehealth.platform.pharmacy.count;

// 409: the store has a stock count open (StockCountLock).
public class StockLocationCountingException extends RuntimeException {
    public StockLocationCountingException() {
        super("A stock count is open on this store. Post or cancel the count before issuing from it or "
                + "receiving into it.");
    }
}
