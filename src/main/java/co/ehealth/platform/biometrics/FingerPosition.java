package co.ehealth.platform.biometrics;

// ISO/IEC 19794 finger order (1 = right thumb .. 10 = left little), and the same
// ten names the scanner agent and the web app use, so a finger keeps one
// identity from the scanner glass to storage.
public enum FingerPosition {
    RIGHT_THUMB,
    RIGHT_INDEX,
    RIGHT_MIDDLE,
    RIGHT_RING,
    RIGHT_LITTLE,
    LEFT_THUMB,
    LEFT_INDEX,
    LEFT_MIDDLE,
    LEFT_RING,
    LEFT_LITTLE
}
