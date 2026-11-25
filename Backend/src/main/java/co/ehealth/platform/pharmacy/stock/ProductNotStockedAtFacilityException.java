package co.ehealth.platform.pharmacy.stock;

// PharmacyReceiptService — receiving requires the product to already be in
// this facility's assortment (plan section 4). Add it to the assortment
// first, then receive.
public class ProductNotStockedAtFacilityException extends RuntimeException {
    public ProductNotStockedAtFacilityException() {
        super("This facility doesn't stock this product. Switch it on for this facility under Pharmacy > Product Catalogue before receiving it.");
    }
}
