package co.ehealth.platform.pharmacy.requisition;

import co.ehealth.platform.pharmacy.demander.DemanderEnums.RequisitionDay;
import co.ehealth.platform.pharmacy.demander.DemanderEnums.RequisitionFrequency;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RequisitionScheduleTest {

    private static final LocalDate FRIDAY_20_NOV = LocalDate.of(2026, 11, 20);
    private static final LocalDate TUESDAY_24_NOV = LocalDate.of(2026, 11, 24);

    @Test
    void onDemandIsAlwaysOnSchedule() {
        RequisitionSchedule.Check check = RequisitionSchedule.check(RequisitionFrequency.ON_DEMAND,
                RequisitionDay.TUESDAY, FRIDAY_20_NOV, null);
        assertTrue(check.onSchedule());
        assertNull(check.nextDue());
    }

    @Test
    void weeklyIsOnItsDayOnly() {
        assertFalse(RequisitionSchedule.check(RequisitionFrequency.WEEKLY, RequisitionDay.TUESDAY, FRIDAY_20_NOV,
                null).onSchedule());
        assertEquals(TUESDAY_24_NOV, RequisitionSchedule.check(RequisitionFrequency.WEEKLY, RequisitionDay.TUESDAY,
                FRIDAY_20_NOV, null).nextDue());
        assertTrue(RequisitionSchedule.check(RequisitionFrequency.WEEKLY, RequisitionDay.TUESDAY, TUESDAY_24_NOV,
                null).onSchedule());
    }

    @Test
    void fortnightlyWaitsTwoWeeksAfterTheLastOnScheduleRequisition() {
        LocalDate lastTuesday = LocalDate.of(2026, 11, 17);
        RequisitionSchedule.Check tooSoon = RequisitionSchedule.check(RequisitionFrequency.FORTNIGHTLY,
                RequisitionDay.TUESDAY, TUESDAY_24_NOV, lastTuesday);
        assertFalse(tooSoon.onSchedule());
        assertEquals(LocalDate.of(2026, 12, 1), tooSoon.nextDue());

        assertTrue(RequisitionSchedule.check(RequisitionFrequency.FORTNIGHTLY, RequisitionDay.TUESDAY,
                LocalDate.of(2026, 12, 1), lastTuesday).onSchedule());
        assertTrue(RequisitionSchedule.check(RequisitionFrequency.FORTNIGHTLY, RequisitionDay.TUESDAY,
                TUESDAY_24_NOV, null).onSchedule());
    }

    @Test
    void monthlyIsTheFirstSuchDayOfTheMonthOnce() {
        LocalDate firstTuesdayDecember = LocalDate.of(2026, 12, 1);
        assertTrue(RequisitionSchedule.check(RequisitionFrequency.MONTHLY, RequisitionDay.TUESDAY,
                firstTuesdayDecember, null).onSchedule());
        RequisitionSchedule.Check later = RequisitionSchedule.check(RequisitionFrequency.MONTHLY,
                RequisitionDay.TUESDAY, TUESDAY_24_NOV, null);
        assertFalse(later.onSchedule());
        assertEquals(firstTuesdayDecember, later.nextDue());
        assertEquals(LocalDate.of(2027, 1, 5), RequisitionSchedule.check(RequisitionFrequency.MONTHLY,
                RequisitionDay.TUESDAY, firstTuesdayDecember, firstTuesdayDecember).nextDue());
    }
}
