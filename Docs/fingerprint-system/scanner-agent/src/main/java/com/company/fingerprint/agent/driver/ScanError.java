package com.company.fingerprint.agent.driver;

/** Error codes sent to the browser as {"type":"error","code":"..."}. */
public enum ScanError {
    NO_DEVICE,
    TIMEOUT,
    BUSY,
    LOW_QUALITY,
    CANCELLED,
    BAD_REQUEST,
    SDK_ERROR
}
