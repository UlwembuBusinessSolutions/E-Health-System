package co.ehealth.platform.visit;

import java.time.LocalDate;
import java.time.Period;

// The PHC headcount age band a visit is counted in, from the patient's age
// on the day of the visit (stored on the visit: the age changes, the count
// for that day doesn't).
public enum PatientCategory {
    UNDER_5,
    AGE_5_TO_9,
    AGE_10_TO_19,
    AGE_20_AND_OLDER;

    public static PatientCategory of(LocalDate dateOfBirth, LocalDate onDate) {
        if (dateOfBirth == null) {
            return null;
        }
        int age = Period.between(dateOfBirth, onDate).getYears();
        if (age < 5) {
            return UNDER_5;
        }
        if (age < 10) {
            return AGE_5_TO_9;
        }
        return age < 20 ? AGE_10_TO_19 : AGE_20_AND_OLDER;
    }
}
