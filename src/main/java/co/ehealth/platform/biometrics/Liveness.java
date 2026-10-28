package co.ehealth.platform.biometrics;

// The scanner's fake-finger (presentation attack) check. FAKE exists so the
// capture request can say so and get a clear refusal back; it is never stored
// (V60's CHECK constraint allows only LIVE and NOT_CHECKED).
public enum Liveness {
    LIVE,
    NOT_CHECKED,
    FAKE
}
