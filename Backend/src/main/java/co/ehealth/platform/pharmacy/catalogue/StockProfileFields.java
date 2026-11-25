package co.ehealth.platform.pharmacy.catalogue;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.PositiveOrZero;

import java.math.BigDecimal;
import java.util.UUID;

// How one clinic keeps a product (Tshwane's "Stock Profile"): whether it is
// stocked there, where it is shelved, its levels and the numbers the level
// calculator works from. stocked, minimum and maximum live on the clinic's
// assortment row; the rest on its stock profile.
public record StockProfileFields(
        boolean stocked,
        UUID binLocationId,
        @PositiveOrZero Integer minimum,
        @PositiveOrZero Integer maximum,
        @PositiveOrZero Integer safetyStock,
        @PositiveOrZero Integer leadTimeDays,
        @PositiveOrZero Integer reviewPeriodDays,
        @PositiveOrZero @Digits(integer = 10, fraction = 2) BigDecimal reorderPoint,
        @PositiveOrZero @Digits(integer = 4, fraction = 2) BigDecimal safetyFactor,
        @PositiveOrZero Integer orderCycleDays,
        boolean autoReturn,
        @PositiveOrZero @Digits(integer = 10, fraction = 2) BigDecimal avgMonthlyConsumption,
        @PositiveOrZero @Digits(integer = 10, fraction = 2) BigDecimal stdDeviation,
        @PositiveOrZero @Digits(integer = 2, fraction = 2) BigDecimal serviceLevelZ) {

    // The same profile with the stocked switch set and any of the given
    // levels and bin filled in (a null keeps the current value).
    StockProfileFields stocking(boolean stocked, Integer minimum, Integer maximum, UUID binLocationId) {
        return new StockProfileFields(stocked, binLocationId != null ? binLocationId : this.binLocationId,
                minimum != null ? minimum : this.minimum, maximum != null ? maximum : this.maximum, safetyStock,
                leadTimeDays, reviewPeriodDays, reorderPoint, safetyFactor, orderCycleDays, autoReturn,
                avgMonthlyConsumption, stdDeviation, serviceLevelZ);
    }

    // A clinic that has never set the product up.
    static StockProfileFields notStocked() {
        return new StockProfileFields(false, null, null, null, null, null, null, null, null, null, false, null, null,
                null);
    }
}
