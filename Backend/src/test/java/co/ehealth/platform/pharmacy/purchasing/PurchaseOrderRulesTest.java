package co.ehealth.platform.pharmacy.purchasing;

import co.ehealth.platform.pharmacy.catalogue.ProductPackSizes;
import co.ehealth.platform.pharmacy.purchasing.PurchaseOrderRules.StockLevels;
import co.ehealth.platform.pharmacy.stock.PharmacyValidationException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PurchaseOrderRulesTest {

    @Test
    void suggestionTopsUpToTheMaximumCountingStockAlreadyOnOrder() {
        // 120 max - (30 on hand + 28 on order) = 62 units short = 3 packs of 28 (rounded up).
        assertEquals(3, PurchaseOrderRules.suggestedPacks(new StockLevels(30, 28, 40, 120), 28));
    }

    @Test
    void noMaximumMeansNoSuggestion() {
        assertNull(PurchaseOrderRules.suggestedPacks(new StockLevels(0, 0, null, null), 28));
    }

    @Test
    void atOrAboveTheMaximumSuggestsNothing() {
        assertEquals(0, PurchaseOrderRules.suggestedPacks(new StockLevels(100, 20, null, 120), 28));
    }

    @Test
    void orderingPastTheMaximumByAWholePackIsFlaggedButAProductWithNoMaximumNeverIs() {
        // 20 units short of 120: one pack of 28 rounds up to 128 and is fine; a second pack is not needed.
        StockLevels levels = new StockLevels(100, 0, 40, 120);
        assertFalse(PurchaseOrderRules.takesAboveMaximum(levels, 1, 28));
        assertTrue(PurchaseOrderRules.takesAboveMaximum(levels, 2, 28));
        assertFalse(PurchaseOrderRules.takesAboveMaximum(levels, 20, 1));
        assertTrue(PurchaseOrderRules.takesAboveMaximum(levels, 21, 1));
        // Already at the maximum, counting stock on order: any order is above it.
        assertTrue(PurchaseOrderRules.takesAboveMaximum(new StockLevels(100, 20, 40, 120), 1, 1));
        // Tshwane's trap: a product with no maximum can always be ordered.
        assertFalse(PurchaseOrderRules.takesAboveMaximum(new StockLevels(0, 0, null, null), 99_999, 56));
    }

    @Test
    void theSuggestionNeverNeedsAnAboveMaximumReason() {
        int[] packSizes = {1, 7, 28, 56, 100};
        for (int unitsPerPack : packSizes) {
            for (long available = 0; available <= 130; available += 13) {
                StockLevels levels = new StockLevels(available, 0, 40, 120);
                int suggested = PurchaseOrderRules.suggestedPacks(levels, unitsPerPack);
                assertFalse(suggested > 0 && PurchaseOrderRules.takesAboveMaximum(levels, suggested, unitsPerPack),
                        suggested + " packs of " + unitsPerPack + " with " + available + " available");
                assertTrue(PurchaseOrderRules.takesAboveMaximum(levels, suggested + 1, unitsPerPack),
                        "one pack more than suggested is above the maximum");
            }
        }
    }

    @Test
    void belowMinimumCountsStockOnOrder() {
        assertTrue(PurchaseOrderRules.isBelowMinimum(new StockLevels(20, 20, 40, 120)));
        assertFalse(PurchaseOrderRules.isBelowMinimum(new StockLevels(20, 21, 40, 120)));
        assertFalse(PurchaseOrderRules.isBelowMinimum(new StockLevels(0, 0, null, 120)));
    }

    @Test
    void looseCountedProductsHoldPackSizeUnitsAndEverythingElseIsOneUnitAPack() {
        assertEquals(28, ProductPackSizes.unitsPerPack("TABLET", new BigDecimal("28.000")));
        assertEquals(1, ProductPackSizes.unitsPerPack("BOTTLE", new BigDecimal("240")));
        assertEquals(1, ProductPackSizes.unitsPerPack("CAPSULE", null));
    }

    @Test
    void packsTimesPackSizeMustFitTheStockCount() {
        PurchaseOrderRules.requireCountableUnits(99_999, 21_475, "Gauze");
        assertThrows(PharmacyValidationException.class,
                () -> PurchaseOrderRules.requireCountableUnits(99_999, 21_476, "Gauze"));
    }

    @Test
    void packsMustBeBetweenOneAndTheMaximum() {
        assertThrows(PharmacyValidationException.class, () -> PurchaseOrderRules.requirePacks(0, "Abacavir"));
        assertThrows(PharmacyValidationException.class, () -> PurchaseOrderRules.requirePacks(100_000, "Abacavir"));
        PurchaseOrderRules.requirePacks(99_999, "Abacavir");
    }

    @Test
    void voucherIsTrimmedAndCheckedAndBlankMeansNone() {
        assertEquals("ULW PO 2", PurchaseOrderRules.voucher("  ULW   PO 2 "));
        assertNull(PurchaseOrderRules.voucher("   "));
        assertThrows(PharmacyValidationException.class, () -> PurchaseOrderRules.voucher("ULW#1"));
        assertThrows(PharmacyValidationException.class, () -> PurchaseOrderRules.voucher("V".repeat(41)));
    }

    @Test
    void chargesAreRandsAndCentsWithinLimits() {
        assertEquals(new BigDecimal("0.00"), PurchaseOrderRules.charges(null));
        assertEquals(new BigDecimal("25.50"), PurchaseOrderRules.charges(new BigDecimal("25.5")));
        assertThrows(PharmacyValidationException.class, () -> PurchaseOrderRules.charges(new BigDecimal("-1")));
        assertThrows(PharmacyValidationException.class, () -> PurchaseOrderRules.charges(new BigDecimal("1.234")));
        assertThrows(PharmacyValidationException.class, () -> PurchaseOrderRules.charges(new BigDecimal("1000000.01")));
    }
}
