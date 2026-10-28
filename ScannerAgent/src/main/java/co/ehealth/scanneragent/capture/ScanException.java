package co.ehealth.scanneragent.capture;

// message is shown to the operator as-is, so it is written for them, not for a log.
public class ScanException extends Exception {

    private final ScanError code;

    public ScanException(ScanError code, String message) {
        super(message);
        this.code = code;
    }

    public ScanException(ScanError code, String message, Throwable cause) {
        super(message, cause);
        this.code = code;
    }

    public ScanError code() {
        return code;
    }
}
