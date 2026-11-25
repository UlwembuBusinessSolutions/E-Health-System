package co.ehealth.platform.pharmacy.purchasing;

// Tshwane's three order types. The codes match the catalogue's product order
// type, so the product picker can offer the products bought that way.
public enum OrderType {
    DEPOT("Regional Depot"),
    DDV("DDV"),
    BUY_OUT("Buy Out");

    private final String label;

    OrderType(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
