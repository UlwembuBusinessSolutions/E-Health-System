package co.ehealth.platform.pharmacy.purchasing;

import co.ehealth.platform.pharmacy.purchasing.PurchaseOrderReceivingService.BatchReceipt;
import co.ehealth.platform.pharmacy.stock.PharmacyValidationException;
import co.ehealth.platform.pharmacy.stock.ReceiptFlagReason;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReceivingRulesTest {

    private static final LocalDate EXPIRY = LocalDate.of(2028, 3, 31);
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 25);

    private static BatchReceipt batch(String lot, Integer packs, Integer rejected, ReceiptFlagReason reason, String cost) {
        return new BatchReceipt(lot, EXPIRY, packs, rejected, reason, null, null, null, List.of(),
                cost == null ? null : new BigDecimal(cost));
    }

    @Test
    void aBatchKeepsWhatWasNotRejected() {
        ReceivingRules.Checked checked = ReceivingRules.check(batch(" LOT-A ", 10, 2, ReceiptFlagReason.DAMAGED, "183.75"),
                "Dolutegravir", true, TODAY);
        assertEquals("LOT-A", checked.lotNumber());
        assertEquals(10, checked.packs());
        assertEquals(8, checked.acceptedPacks());
        assertEquals(2, checked.rejectedPacks());
        assertTrue(checked.flagged());
        assertEquals(new BigDecimal("183.75"), checked.invoicePackCost());
    }

    @Test
    void aReasonWithNothingRejectedRecordsTheProblemAndKeepsAll() {
        ReceivingRules.Checked checked = ReceivingRules.check(batch("LOT-A", 4, 0, ReceiptFlagReason.NEAR_EXPIRY, null),
                "Insulin", true, TODAY);
        assertTrue(checked.flagged());
        assertEquals(4, checked.acceptedPacks());
        assertNull(checked.invoicePackCost());
    }

    @Test
    void packsMustBeBetweenOneAndTheMaximum() {
        assertThrows(PharmacyValidationException.class, () -> ReceivingRules.check(batch("L", 0, 0, null, null), "X", true, TODAY));
        assertThrows(PharmacyValidationException.class, () -> ReceivingRules.check(batch("L", null, 0, null, null), "X", true, TODAY));
        assertThrows(PharmacyValidationException.class, () -> ReceivingRules.check(batch("L", 100_000, 0, null, null), "X", true, TODAY));
    }

    @Test
    void anExpiryTrackedProductNeedsABatchNumberOtherProductsDoNot() {
        assertThrows(PharmacyValidationException.class, () -> ReceivingRules.check(batch("  ", 1, 0, null, null), "X", true, TODAY));
        assertEquals("N/A", ReceivingRules.check(batch(null, 1, 0, null, null), "Gauze", false, TODAY).lotNumber());
    }

    @Test
    void anExpiryTrackedProductNeedsAnExpiryDate() {
        BatchReceipt noExpiry = new BatchReceipt("LOT", null, 1, 0, null, null, null, null, List.of(), null);
        PharmacyValidationException refused = assertThrows(PharmacyValidationException.class,
                () -> ReceivingRules.check(noExpiry, "Tenofovir", true, TODAY));
        assertTrue(refused.getMessage().contains("expiry date"));
        assertEquals(1, ReceivingRules.check(noExpiry, "Gauze", false, TODAY).acceptedPacks());
    }

    @Test
    void rejectedPacksNeedAReasonAndCanNotExceedWhatArrived() {
        PharmacyValidationException noReason = assertThrows(PharmacyValidationException.class,
                () -> ReceivingRules.check(batch("L", 5, 1, null, null), "Dolutegravir", true, TODAY));
        assertTrue(noReason.getMessage().contains("Choose why"));
        assertThrows(PharmacyValidationException.class,
                () -> ReceivingRules.check(batch("L", 5, 6, ReceiptFlagReason.SHORT, null), "X", true, TODAY));
        assertThrows(PharmacyValidationException.class,
                () -> ReceivingRules.check(batch("L", 5, -1, ReceiptFlagReason.SHORT, null), "X", true, TODAY));
    }

    @Test
    void theInvoicePackCostIsRandsAndCents() {
        assertThrows(PharmacyValidationException.class, () -> ReceivingRules.invoicePackCost(new BigDecimal("-1"), "X"));
        assertThrows(PharmacyValidationException.class, () -> ReceivingRules.invoicePackCost(new BigDecimal("1.234"), "X"));
        assertEquals(new BigDecimal("12.50"), ReceivingRules.invoicePackCost(new BigDecimal("12.5"), "X"));
    }

    @Test
    void aLineCanNotTakeMoreThanIsStillOwed() {
        ReceivingRules.requireWithinOwed("Dolutegravir", 3, 3);
        PharmacyValidationException tooMany = assertThrows(PharmacyValidationException.class,
                () -> ReceivingRules.requireWithinOwed("Dolutegravir", 4, 3));
        assertTrue(tooMany.getMessage().contains("only 3 still owed"), tooMany.getMessage());
        assertFalse(tooMany.getMessage().isBlank());
    }

    @Test
    void aBatchIsExpiredTheDayAfterItsExpiryDateAtTheClinic() {
        BatchReceipt lastDay = new BatchReceipt("LOT", TODAY, 1, 0, null, null, null, null, List.of(), null);
        assertEquals(1, ReceivingRules.check(lastDay, "Tenofovir", true, TODAY).acceptedPacks());
        BatchReceipt yesterday = new BatchReceipt("LOT", TODAY.minusDays(1), 1, 0, null, null, null, null, List.of(), null);
        PharmacyValidationException refused = assertThrows(PharmacyValidationException.class,
                () -> ReceivingRules.check(yesterday, "Tenofovir", true, TODAY));
        assertTrue(refused.getMessage().contains("expired on 24 Nov 2026"), refused.getMessage());
    }
}
