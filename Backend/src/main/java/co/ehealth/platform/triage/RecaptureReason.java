package co.ehealth.platform.triage;

// Why vitals were taken again later in the same visit (V75). The earlier
// reading stays on the record; this says why the new one was needed.
public enum RecaptureReason {
    LONG_WAIT,
    CONDITION_CHANGED,
    CLINICIAN_REQUEST,
    OTHER
}
