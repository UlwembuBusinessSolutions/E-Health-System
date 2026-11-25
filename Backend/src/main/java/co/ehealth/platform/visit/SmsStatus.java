package co.ehealth.platform.visit;

// Outcome of texting a token number to the patient. NOT_CONFIGURED means no
// SMS service is connected yet (core/notification/SmsGateway): the number is
// kept on the token, nothing was sent, and the token itself is unaffected.
public enum SmsStatus {
    SENT,
    NOT_CONFIGURED,
    FAILED
}
