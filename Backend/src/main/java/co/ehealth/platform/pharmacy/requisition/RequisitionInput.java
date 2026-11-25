package co.ehealth.platform.pharmacy.requisition;

import co.ehealth.platform.pharmacy.stock.PharmacyValidationException;

import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

// What the requester sends, checked and tidied before anything is looked up:
// required fields, sensible quantities, one line per product, text lengths.
public record RequisitionInput(UUID demanderId, RequisitionPriority priority, LocalDate requiredBy,
                               String offScheduleReason, List<LineInput> lines) {

    static final int MAX_QUANTITY = 100_000;
    static final int MAX_LINES = 500;

    public record LineInput(UUID productId, Integer quantity, String reason) {
    }

    /** Checks the input and returns it with text trimmed and blanks as null. */
    public RequisitionInput clean(LocalDate today) {
        if (demanderId == null) {
            throw new PharmacyValidationException("Please select the demander asking for the stock.");
        }
        if (priority == null) {
            throw new PharmacyValidationException("Please choose a priority.");
        }
        if (requiredBy == null) {
            throw new PharmacyValidationException("Please give the date the stock is required by.");
        }
        if (requiredBy.isBefore(today)) {
            throw new PharmacyValidationException("The required-by date can't be in the past.");
        }
        List<LineInput> safeLines = lines == null ? List.of() : lines;
        if (safeLines.size() > MAX_LINES) {
            throw new PharmacyValidationException("A requisition can have at most " + MAX_LINES + " products.");
        }
        Set<UUID> seen = new HashSet<>();
        List<LineInput> cleanLines = safeLines.stream().map(line -> {
            if (line == null || line.productId() == null) {
                throw new PharmacyValidationException("Every line needs a product.");
            }
            if (!seen.add(line.productId())) {
                throw new PharmacyValidationException("A product can only be on a requisition once.");
            }
            if (line.quantity() == null || line.quantity() < 1 || line.quantity() > MAX_QUANTITY) {
                throw new PharmacyValidationException("Every quantity must be between 1 and " + MAX_QUANTITY + ".");
            }
            return new LineInput(line.productId(), line.quantity(), text(line.reason(), 300, "A line's reason"));
        }).toList();
        return new RequisitionInput(demanderId, priority, requiredBy,
                text(offScheduleReason, 500, "The reason for sending it now"), cleanLines);
    }

    static String text(String value, int max, String what) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.length() > max) {
            throw new PharmacyValidationException(what + " can be at most " + max + " characters.");
        }
        return trimmed;
    }
}
