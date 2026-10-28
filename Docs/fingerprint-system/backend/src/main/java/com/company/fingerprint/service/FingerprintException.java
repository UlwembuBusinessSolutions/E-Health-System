package com.company.fingerprint.service;

import org.springframework.http.HttpStatus;

/** Business errors with the HTTP status and a stable code React can switch on. */
public class FingerprintException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    public FingerprintException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public HttpStatus status() { return status; }
    public String code() { return code; }
}
