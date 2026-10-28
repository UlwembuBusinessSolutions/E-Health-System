package co.ehealth.platform.biometrics;

// The 4-4-2 placement a finger was captured in, or SINGLE for a one-finger
// recapture. Recorded per image because a slap and a lone finger behave
// differently later (e.g. for matching), not just for display.
public enum CaptureMode {
    RIGHT_FOUR,
    LEFT_FOUR,
    TWO_THUMBS,
    SINGLE
}
