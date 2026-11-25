package co.ehealth.platform.pharmacy.purchasing;

import co.ehealth.platform.pharmacy.purchasing.PurchaseOrderReceivingService.BatchReceipt;
import co.ehealth.platform.pharmacy.stock.PharmacyValidationException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

// The input rules of one GRN batch and one GRN line, free of persistence so
// they can be read and tested on their own. Expiry is judged by the clinic's
// date here (the receipt's own check uses the server's); cold chain and serials
// are the receipt's rules (ReceiptLineValidator) and are checked there.
final class ReceivingRules {

    static final BigDecimal MAX_PACK_COST = new BigDecimal("1000000.00");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);

    private ReceivingRules() {
    }

    /** A batch after its checks: what was delivered, kept and refused, in packs. */
    record Checked(String lotNumber, int packs, int acceptedPacks, int rejectedPacks, boolean flagged, String note,
                   BigDecimal invoicePackCost) {
    }

    /** clinicToday is the clinic's date, not the server's: a batch is expired the day after its expiry date there. */
    static Checked check(BatchReceipt batch, String productName, boolean expiryTracked, LocalDate clinicToday) {
        if (batch == null) {
            throw new PharmacyValidationException("A batch of " + productName + " is empty. Remove it or fill it in.");
        }
        int packs = batch.packs() == null ? 0 : batch.packs();
        if (packs < 1 || packs > PurchaseOrderRules.MAX_PACKS) {
            throw new PharmacyValidationException("Enter between 1 and " + PurchaseOrderRules.MAX_PACKS + " packs for each batch of "
                    + productName + ", or remove the batch.");
        }
        String lot = PurchaseOrderRules.text(batch.lotNumber(), 100, "The batch number");
        if (lot == null && expiryTracked) {
            throw new PharmacyValidationException("Enter the batch number for " + productName + ".");
        }
        if (batch.expiryDate() == null && expiryTracked) {
            throw new PharmacyValidationException("Enter the expiry date of each batch of " + productName + ".");
        }
        if (batch.expiryDate() != null && batch.expiryDate().isBefore(clinicToday)) {
            throw new PharmacyValidationException(productName + " batch " + (lot == null ? "" : lot + " ") + "expired on "
                    + DAY.format(batch.expiryDate()) + ". Expired stock can't be received - refuse it and tell the supplier.");
        }
        int rejected = batch.rejectedPacks() == null ? 0 : batch.rejectedPacks();
        if (rejected < 0 || rejected > packs) {
            throw new PharmacyValidationException("Rejected packs of " + productName + " must be between 0 and the "
                    + packs + " delivered.");
        }
        if (rejected > 0 && batch.rejectReason() == null) {
            throw new PharmacyValidationException("Choose why packs of " + productName
                    + " were rejected (damaged, short, wrong item or near expiry).");
        }
        String note = PurchaseOrderRules.text(batch.rejectNote(), 300, "The note");
        return new Checked(lot == null ? "N/A" : lot, packs, packs - rejected, rejected, batch.rejectReason() != null,
                note, invoicePackCost(batch.invoicePackCost(), productName));
    }

    /** A line can't take more than the supplier still owes on it. */
    static void requireWithinOwed(String productName, int acceptedPacks, int owedPacks) {
        if (acceptedPacks > owedPacks) {
            throw new PharmacyValidationException(acceptedPacks + (acceptedPacks == 1 ? " pack" : " packs") + " of "
                    + productName + " accepted, but only " + owedPacks + " still owed on the order. Reject the extra, "
                    + "or receive it on the ordinary Receive screen.");
        }
    }

    static BigDecimal invoicePackCost(BigDecimal raw, String productName) {
        if (raw == null) {
            return null;
        }
        if (raw.signum() < 0 || raw.compareTo(MAX_PACK_COST) > 0 || raw.stripTrailingZeros().scale() > 2) {
            throw new PharmacyValidationException("The invoice pack cost of " + productName
                    + " must be rands and cents between R 0 and R 1,000,000.");
        }
        return raw.setScale(2, RoundingMode.UNNECESSARY);
    }
}
