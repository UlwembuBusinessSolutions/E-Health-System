package co.ehealth.platform.pharmacy.supplier;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

// One of a supplier's addresses, as stored (pharmacy_supplier_addresses).
@Embeddable
public class SupplierAddress {

    @Column(length = 300)
    private String street;

    @Column(length = 100)
    private String suburb;

    @Column(length = 100)
    private String city;

    @Column(name = "postal_code", length = 10)
    private String postalCode;

    @Column(length = 100)
    private String country;

    protected SupplierAddress() {
    }

    SupplierAddress(SupplierDetails.Address address) {
        this.street = address.street();
        this.suburb = address.suburb();
        this.city = address.city();
        this.postalCode = address.postalCode();
        this.country = address.country();
    }

    SupplierDetails.Address toAddress() {
        return new SupplierDetails.Address(street, suburb, city, postalCode, country);
    }
}
