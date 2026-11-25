package co.ehealth.platform.pharmacy.requisition;

import co.ehealth.platform.pharmacy.demander.DemanderDetails;
import co.ehealth.platform.pharmacy.demander.DemanderEnums.RequisitionDay;
import co.ehealth.platform.pharmacy.demander.DemanderEnums.RequisitionFrequency;
import co.ehealth.platform.pharmacy.demander.DemanderEnums.UnitType;
import co.ehealth.platform.pharmacy.stock.PharmacyValidationException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RequisitionPolicyTest {

    private static final UUID PARACETAMOL = UUID.randomUUID();
    private static final UUID OXYTOCIN = UUID.randomUUID();
    private static final RequisitionSchedule.Check ON = new RequisitionSchedule.Check(true, LocalDate.of(2026, 11, 20));
    private static final RequisitionSchedule.Check OFF = new RequisitionSchedule.Check(false, LocalDate.of(2026, 11, 24));

    private static DemanderDetails ward(boolean restrictItems, boolean allowUrgent, String maxValue) {
        return new DemanderDetails(UUID.randomUUID(), UnitType.WARD, "Paediatric Ward", null, null, null, null, null,
                UUID.randomUUID(), 20, false, false, null, null, null, null, null, null, null, null, null, null,
                null, null, List.of(), restrictItems, allowUrgent, true, false, false, RequisitionFrequency.FORTNIGHTLY,
                RequisitionDay.TUESDAY, new BigDecimal(maxValue), null);
    }

    private static RequisitionPolicy.Submission submission(RequisitionPriority priority, String reason, String value,
                                                           Map<UUID, String> products) {
        return new RequisitionPolicy.Submission(priority, reason, new BigDecimal(value), products);
    }

    @Test
    void onScheduleNeedsNoReason() {
        assertNull(RequisitionPolicy.check("Paediatric Ward", ward(true, true, "50000"), Set.of(PARACETAMOL), ON,
                submission(RequisitionPriority.ROUTINE, null, "369.00", Map.of(PARACETAMOL, "Paracetamol 500mg"))));
    }

    @Test
    void anItemNotAuthorisedIsRefusedWhenTheDemanderIsRestricted() {
        PharmacyValidationException e = assertThrows(PharmacyValidationException.class, () -> RequisitionPolicy.check(
                "Paediatric Ward", ward(true, true, "50000"), Set.of(PARACETAMOL), ON,
                submission(RequisitionPriority.ROUTINE, null, "10", Map.of(OXYTOCIN, "Oxytocin 10 IU/mL"))));
        assertTrue(e.getMessage().startsWith("Oxytocin 10 IU/mL isn't on Paediatric Ward's authorised items"));
        assertNull(RequisitionPolicy.check("Paediatric Ward", ward(false, true, "50000"), Set.of(), ON,
                submission(RequisitionPriority.ROUTINE, null, "10", Map.of(OXYTOCIN, "Oxytocin 10 IU/mL"))));
    }

    @Test
    void urgentOnlyWhenAllowed() {
        assertThrows(PharmacyValidationException.class, () -> RequisitionPolicy.check("Paediatric Ward",
                ward(false, false, "0"), Set.of(), ON, submission(RequisitionPriority.EMERGENCY, null, "10", Map.of())));
    }

    @Test
    void aboveTheMaximumValueIsRefusedAndZeroMeansNoLimit() {
        PharmacyValidationException e = assertThrows(PharmacyValidationException.class, () -> RequisitionPolicy.check(
                "Paediatric Ward", ward(false, true, "1000"), Set.of(), ON,
                submission(RequisitionPriority.ROUTINE, null, "1248.40", Map.of())));
        assertEquals("This requisition is worth R 1,248.40, above Paediatric Ward's limit of R 1,000.00. Remove items"
                + " or split it into smaller requisitions.", e.getMessage());
        assertNull(RequisitionPolicy.check("Paediatric Ward", ward(false, true, "0"), Set.of(), ON,
                submission(RequisitionPriority.ROUTINE, null, "999999", Map.of())));
    }

    @Test
    void offScheduleRoutineNeedsAReasonButUrgentDoesNot() {
        PharmacyValidationException e = assertThrows(PharmacyValidationException.class, () -> RequisitionPolicy.check(
                "Paediatric Ward", ward(false, true, "0"), Set.of(), OFF,
                submission(RequisitionPriority.ROUTINE, null, "10", Map.of())));
        assertEquals("Today isn't Paediatric Ward's requisition day (the next is Tue 24 Nov). Give a reason to send"
                + " it now.", e.getMessage());
        assertEquals("Ran out over the weekend", RequisitionPolicy.check("Paediatric Ward", ward(false, true, "0"),
                Set.of(), OFF, submission(RequisitionPriority.ROUTINE, "Ran out over the weekend", "10", Map.of())));
        assertEquals("Emergency requisition", RequisitionPolicy.check("Paediatric Ward", ward(false, true, "0"),
                Set.of(), OFF, submission(RequisitionPriority.EMERGENCY, null, "10", Map.of())));
    }
}
