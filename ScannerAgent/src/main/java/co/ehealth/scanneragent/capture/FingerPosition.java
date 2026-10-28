package co.ehealth.scanneragent.capture;

// Same ten names, in the same ISO/IEC 19794 order (1 = right thumb .. 10 = left
// little), as the backend's FingerPosition and the web app's FingerPosition type,
// so a finger keeps one identity from the scanner all the way into storage.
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
