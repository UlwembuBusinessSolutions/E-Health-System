package co.ehealth.platform.pharmacy.requisition;

import co.ehealth.platform.pharmacy.Rands;
import co.ehealth.platform.pharmacy.demander.DemanderDetails;
import co.ehealth.platform.pharmacy.stock.PharmacyValidationException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

// The demander's requisition settings, enforced when a requisition is
// submitted (Tshwane stores these but lets anything through):
//  - only its authorised items, when "Restrict to authorised items" is on;
//  - no Urgent or Emergency unless "Allow urgent requisitions" is on;
//  - not above its maximum requisition value;
//  - a routine requisition off its schedule needs a reason. An urgent one
//    is sent at once: its priority is the reason.
public final class RequisitionPolicy {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH);

    private RequisitionPolicy() {
    }

    /** What the policy needs to know about the requisition being submitted. */
    public record Submission(RequisitionPriority priority, String offScheduleReason, BigDecimal value,
                             Map<UUID, String> productNames) {
    }

    /** Returns the off-schedule reason to store: null when it is on schedule. */
    public static String check(String demanderName, DemanderDetails demander, Set<UUID> authorisedProductIds,
                               RequisitionSchedule.Check schedule, Submission submission) {
        if (demander.restrictItems()) {
            submission.productNames().forEach((productId, name) -> {
                if (!authorisedProductIds.contains(productId)) {
                    throw new PharmacyValidationException(name + " isn't on " + demanderName
                            + "'s authorised items. Ask the pharmacy to add it, or remove it from the requisition.");
                }
            });
        }
        if (submission.priority().isUrgent() && !demander.allowUrgent()) {
            throw new PharmacyValidationException(demanderName + " can't send urgent requisitions. Choose Routine,"
                    + " or ask the pharmacy to allow urgent requisitions for it.");
        }
        BigDecimal limit = demander.maxRequisitionValue();
        if (limit != null && limit.signum() > 0 && submission.value().compareTo(limit) > 0) {
            throw new PharmacyValidationException("This requisition is worth " + Rands.format(submission.value())
                    + ", above " + demanderName + "'s limit of " + Rands.format(limit)
                    + ". Remove items or split it into smaller requisitions.");
        }
        if (schedule.onSchedule()) {
            return null;
        }
        if (submission.priority().isUrgent()) {
            return submission.offScheduleReason() != null ? submission.offScheduleReason()
                    : submission.priority().label() + " requisition";
        }
        if (submission.offScheduleReason() == null) {
            throw new PharmacyValidationException("Today isn't " + demanderName + "'s requisition day (the next is "
                    + nextDue(schedule.nextDue()) + "). Give a reason to send it now.");
        }
        return submission.offScheduleReason();
    }

    private static String nextDue(LocalDate date) {
        return date == null ? "not set" : date.format(DAY);
    }
}
