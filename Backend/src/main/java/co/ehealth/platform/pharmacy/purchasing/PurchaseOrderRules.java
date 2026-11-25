package co.ehealth.platform.pharmacy.purchasing;

import co.ehealth.platform.pharmacy.stock.PharmacyValidationException;
import co.ehealth.platform.pharmacy.reorder.ReorderSuggestion;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.regex.Pattern;

// The arithmetic and input rules of a purchase order, free of persistence so
// they can be read and tested on their own.
final class PurchaseOrderRules {

    static final int MAX_PACKS = 99_999;
    static final BigDecimal MAX_CHARGES = new BigDecimal("1000000.00");
    private static final Pattern VOUCHER = Pattern.compile("[A-Za-z0-9][A-Za-z0-9 /._-]{0,39}");

    private PurchaseOrderRules() {
    }

    /** The stock a clinic holds and expects for one product, in stock units. */
    record StockLevels(long onHand, long onOrder, Integer minimum, Integer maximum) {

        long available() {
            return onHand + onOrder;
        }
    }

    /**
     * Packs to order to bring stock (on hand plus already on order) back up to
     * the maximum, rounded up to whole packs. No maximum means no suggestion.
     */
    static Integer suggestedPacks(StockLevels levels, int unitsPerPack) {
        if (levels.maximum() == null) {
            return null;
        }
        int units = ReorderSuggestion.suggestedQuantity(levels.maximum(), levels.available(), unitsPerPack);
        return units / unitsPerPack;
    }

    /**
     * Whether these packs take the clinic past its maximum by a whole pack or
     * more: stock (on hand plus on order) would reach the maximum even without
     * the last pack. Rounding the last pack up is not "above the maximum",
     * since suppliers sell whole packs and the suggestion rounds up too. No
     * maximum: never.
     */
    static boolean takesAboveMaximum(StockLevels levels, int packs, int unitsPerPack) {
        return levels.maximum() != null && packs > 0
                && levels.available() + (long) (packs - 1) * unitsPerPack >= levels.maximum();
    }

    static boolean isBelowMinimum(StockLevels levels) {
        return levels.minimum() != null && levels.available() <= levels.minimum();
    }

    static void requirePacks(int packs, String productName) {
        if (packs < 1 || packs > MAX_PACKS) {
            throw new PharmacyValidationException("Order between 1 and " + MAX_PACKS + " packs of " + productName + ".");
        }
    }

    /** Stock is counted in whole units up to Integer.MAX_VALUE, so packs × pack size must fit. */
    static void requireCountableUnits(int packs, int unitsPerPack, String productName) {
        if ((long) packs * unitsPerPack > Integer.MAX_VALUE) {
            throw new PharmacyValidationException(packs + " packs of " + productName
                    + " is more units than stock can count. Order fewer packs.");
        }
    }

    /** Trimmed, single-spaced, and checked; null when blank. */
    static String voucher(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String clean = raw.trim().replaceAll("\\s+", " ");
        if (!VOUCHER.matcher(clean).matches()) {
            throw new PharmacyValidationException("A voucher number is up to 40 letters, digits, spaces and / . _ -.");
        }
        return clean;
    }

    static BigDecimal charges(BigDecimal raw) {
        if (raw == null) {
            return BigDecimal.ZERO.setScale(2);
        }
        if (raw.signum() < 0 || raw.compareTo(MAX_CHARGES) > 0) {
            throw new PharmacyValidationException("Charges must be between R 0 and R 1,000,000.");
        }
        if (raw.stripTrailingZeros().scale() > 2) {
            throw new PharmacyValidationException("Charges can't have more than 2 decimal places (cents).");
        }
        return raw.setScale(2, RoundingMode.UNNECESSARY);
    }

    /** Trimmed text within a length, or null when blank. */
    static String text(String raw, int maxLength, String what) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String clean = raw.trim();
        if (clean.length() > maxLength) {
            throw new PharmacyValidationException(what + " can be at most " + maxLength + " characters.");
        }
        return clean;
    }
}
