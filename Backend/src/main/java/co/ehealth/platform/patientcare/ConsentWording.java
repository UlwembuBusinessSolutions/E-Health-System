package co.ehealth.platform.patientcare;

import co.ehealth.platform.patientcare.ConsentForm.Decision;
import co.ehealth.platform.patientcare.ConsentForm.Signer;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

// The wording of the City of Tshwane's consent and refusal forms, with the
// blanks filled in. What the server stores as signed (ConsentForm.statement);
// the Patient Care page lays the same sentences out with the blanks inline.
public final class ConsentWording {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private ConsentWording() {
    }

    public static String statement(Decision decision, Signer signer, String patientName, String guardianName,
                                   String procedure, String clinicName, LocalDate date) {
        String on = " at " + clinicName + " on " + DATE.format(date) + ".";
        if (decision == Decision.CONSENT) {
            return signer == Signer.GUARDIAN
                    ? "I, " + guardianName + ", parent/guardian, give permission for " + patientName
                            + " to undergo the following procedure/test: " + procedure + ", to be done" + on
                    : "I, " + patientName + ", give permission to undergo the following procedure: " + procedure
                            + ", to be done" + on;
        }
        return signer == Signer.GUARDIAN
                ? "I, " + guardianName + ", the parent/guardian, refuse that " + patientName
                        + " undergo the following test, treatment or procedure: " + procedure + "," + on
                : "I, " + patientName + ", refuse to undergo the following test, treatment or procedure: " + procedure
                        + "," + on;
    }
}
