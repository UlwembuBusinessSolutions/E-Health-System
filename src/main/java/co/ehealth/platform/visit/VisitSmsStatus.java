package co.ehealth.platform.visit;

public enum VisitSmsStatus {
    PENDING,
    SENT, // Provider acceptance, not proof of delivery to the handset.
    NOT_CONFIGURED,
    NO_MOBILE_NUMBER,
    INVALID_MOBILE_NUMBER,
    FAILED
}
