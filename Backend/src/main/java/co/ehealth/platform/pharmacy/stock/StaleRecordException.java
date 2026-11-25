package co.ehealth.platform.pharmacy.stock;

// A save made over someone else's change: the record moved on since the
// screen loaded it. Answered 409 with fieldErrors.conflict = "stale", so the
// screen can offer to reload.
public class StaleRecordException extends RuntimeException {

    public StaleRecordException(String message) {
        super(message);
    }

    /** Refuses the save when the screen's version is not the stored one; no version means no check. */
    public static void check(Long expected, long actual, String what) {
        if (expected != null && expected != actual) {
            throw new StaleRecordException("Someone else changed this " + what
                    + " since you opened it. Reload to see their change, then make yours again.");
        }
    }
}
