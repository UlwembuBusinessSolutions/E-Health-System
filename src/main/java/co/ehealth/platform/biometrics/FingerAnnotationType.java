package co.ehealth.platform.biometrics;

public enum FingerAnnotationType {
    AMPUTATED,
    // Bandaged, cut, burnt: no usable print today, but maybe later.
    INJURED,
    UNABLE_TO_CAPTURE,
    // Not a missing finger: the image was kept despite a poor NFIQ 2 score,
    // after retrying, with the operator's reason.
    LOW_QUALITY_ACCEPTED;

    public boolean isMissing() {
        return this != LOW_QUALITY_ACCEPTED;
    }
}
