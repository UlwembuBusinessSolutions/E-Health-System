package co.ehealth.platform.pharmacy.requisition;

import co.ehealth.platform.pharmacy.demander.DemanderEnums.RequisitionDay;
import co.ehealth.platform.pharmacy.demander.DemanderEnums.RequisitionFrequency;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;

// When a demander may send a routine requisition, from its frequency and day
// (Tshwane's Requisition Frequency / Requisition Day, which Tshwane stores but
// never checks):
//  - weekly: on the day;
//  - fortnightly: on the day, two weeks or more after its last on-schedule one;
//  - monthly: on the first such day of the month, once a month;
//  - on demand, or no day set: any day.
// Sending off schedule is allowed with a reason (RequisitionPolicy).
public final class RequisitionSchedule {

    private RequisitionSchedule() {
    }

    /** nextDue is the next day it may be sent on schedule: today when it is on schedule now, null for on demand. */
    public record Check(boolean onSchedule, LocalDate nextDue) {
    }

    public static Check check(RequisitionFrequency frequency, RequisitionDay day, LocalDate today,
                              LocalDate lastOnSchedule) {
        if (frequency == null || frequency == RequisitionFrequency.ON_DEMAND || day == null) {
            return new Check(true, null);
        }
        DayOfWeek weekday = DayOfWeek.valueOf(day.name());
        LocalDate nextDue = switch (frequency) {
            case WEEKLY -> today.with(TemporalAdjusters.nextOrSame(weekday));
            case FORTNIGHTLY -> fortnightly(weekday, today, lastOnSchedule);
            case MONTHLY -> monthly(weekday, today, lastOnSchedule);
            case ON_DEMAND -> today;
        };
        return new Check(nextDue.equals(today), nextDue);
    }

    private static LocalDate fortnightly(DayOfWeek weekday, LocalDate today, LocalDate lastOnSchedule) {
        LocalDate earliest = lastOnSchedule == null || lastOnSchedule.plusDays(13).isBefore(today)
                ? today : lastOnSchedule.plusDays(13);
        return earliest.with(TemporalAdjusters.nextOrSame(weekday));
    }

    private static LocalDate monthly(DayOfWeek weekday, LocalDate today, LocalDate lastOnSchedule) {
        LocalDate thisMonth = today.with(TemporalAdjusters.firstInMonth(weekday));
        boolean alreadySentThisMonth = lastOnSchedule != null
                && lastOnSchedule.getYear() == today.getYear() && lastOnSchedule.getMonth() == today.getMonth();
        if (thisMonth.isBefore(today) || alreadySentThisMonth) {
            return today.plusMonths(1).with(TemporalAdjusters.firstInMonth(weekday));
        }
        return thisMonth;
    }
}
