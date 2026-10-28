package co.ehealth.platform.biometrics;

// Who agreed to the fingerprints being taken. GUARDIAN is for a patient who
// can't consent themselves (a young child, say); staff always consent for
// themselves (FingerprintService.captureStaff()).
public enum ConsentGivenBy {
    SUBJECT,
    GUARDIAN
}
