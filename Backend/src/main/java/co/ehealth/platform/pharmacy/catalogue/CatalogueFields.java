package co.ehealth.platform.pharmacy.catalogue;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.Set;
import java.util.UUID;

// Everything the catalogue records about a product beyond its code and
// description, in the order of the editor's tabs. The same shape travels in
// (a save) and out (a read); ids point at CatalogueLookup rows of the list
// named in the comment beside each group.
public record CatalogueFields(
        // Code & Description
        @Size(max = 40) String ecn,
        @Size(max = 40) String nsn,
        @Size(max = 40) String financialCode,
        UUID genericNameId,
        UUID strengthId,
        UUID tradeNameId,
        UUID dosageFormId,
        Set<UUID> extendedPropertyIds,
        boolean excludeGenericInDescription,
        // Pack & Pricing
        @DecimalMin(value = "0", inclusive = false) @Digits(integer = 9, fraction = 3) BigDecimal packSize,
        UUID packTypeId,
        @PositiveOrZero Integer moq,
        @PositiveOrZero @Digits(integer = 12, fraction = 2) BigDecimal packCost,
        @PositiveOrZero @Digits(integer = 5, fraction = 2) BigDecimal markupPercent,
        UUID contractId,
        boolean vatExempt,
        boolean breakPack,
        // Dispensing
        UUID routeId,
        UUID directionId,
        UUID administrationUnitId,
        @Min(0) @Max(8) Integer schedule,
        UUID storageTemperatureId,
        @Size(max = 200) String storageConditions,
        boolean injectable,
        boolean paediatric,
        boolean pregnancy,
        // Classification
        ProductType productType,
        OrderType orderType,
        @Size(max = 20) String atcCode,
        UUID group1Id,
        UUID group2Id,
        UUID categoryId,
        UUID restrictionId,
        UUID formularyLevelId,
        UUID emlStatusId,
        VenClass ven,
        AbcClass abc,
        boolean institution,
        boolean institutionFormulary,
        // Status & Stock (the product-wide part; the rest is per clinic)
        ReorderStatus reorderStatus,
        boolean noReorderAlerts) {

    // A product added before the catalogue existed has no details yet.
    static CatalogueFields blank(ProductType productType) {
        return new CatalogueFields(null, null, null, null, null, null, null, Set.of(), false, null, null, null, null,
                null, null, false, false, null, null, null, null, null, null, false, false, false, productType,
                null, null, null, null, null, null, null, null, null, null, false, false, null, false);
    }

    // The same details with Group 1 set, for stocking a product at a clinic
    // (Tshwane asks for the group first).
    CatalogueFields withGroup1(UUID group1) {
        return new CatalogueFields(ecn, nsn, financialCode, genericNameId, strengthId, tradeNameId, dosageFormId,
                extendedPropertyIds, excludeGenericInDescription, packSize, packTypeId, moq, packCost, markupPercent,
                contractId, vatExempt, breakPack, routeId, directionId, administrationUnitId, schedule,
                storageTemperatureId, storageConditions, injectable, paediatric, pregnancy, productType, orderType,
                atcCode, group1, group2Id, categoryId, restrictionId, formularyLevelId, emlStatusId, ven, abc,
                institution, institutionFormulary, reorderStatus, noReorderAlerts);
    }

    // Tshwane's rule for "Dispensing Ready": a product can be dispensed once
    // these five are known.
    public boolean dispensingReady() {
        return genericNameId != null && strengthId != null && dosageFormId != null && packSize != null
                && routeId != null;
    }
}
