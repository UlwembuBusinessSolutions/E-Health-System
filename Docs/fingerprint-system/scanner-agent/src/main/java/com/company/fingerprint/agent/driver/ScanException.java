package com.company.fingerprint.agent.driver;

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
