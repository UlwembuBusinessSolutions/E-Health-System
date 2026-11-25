package co.ehealth.platform.core.notification;

// The one way the app sends a text message. No SMS service is connected yet,
// so the only implementation is NotConfiguredSmsGateway, which sends nothing.
// To switch SMS on, add a @Component implementing this (for example wrapping
// AwsSmsSender, or another provider); NotConfiguredSmsGateway then steps aside
// automatically (@ConditionalOnMissingBean).
public interface SmsGateway {

    // phoneNumber is international format, e.g. +27821234567.
    Result send(String phoneNumber, String message);

    enum Result {
        SENT,
        NOT_CONFIGURED,
        FAILED
    }
}
