package co.ehealth.platform.core.notification;

// The app's SMS boundary. SmsFlowGateway uses the current organization's settings.
public interface SmsGateway {

    // phoneNumber is international format, e.g. +27821234567.
    Result send(String phoneNumber, String message);

    enum Result {
        // Accepted by the provider; not a handset delivery receipt.
        SENT,
        NOT_CONFIGURED,
        FAILED
    }
}
