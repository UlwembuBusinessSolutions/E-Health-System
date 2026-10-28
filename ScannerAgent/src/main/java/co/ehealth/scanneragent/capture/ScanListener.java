package co.ehealth.scanneragent.capture;

import java.util.List;

// Live progress while a capture is running, relayed to the browser as it happens.
public interface ScanListener {

    void onStatus(ScanState state);

    // A downscaled live frame plus the SDK's per-finger placement quality
    // (GOOD / FAIR / POOR / FINGER_NOT_PRESENT / INVALID_AREA_*), left to right.
    void onPreview(byte[] png, List<String> fingerQualities);

    // FINGER_COUNT_OK, TOO_MANY_FINGERS, TOO_FEW_FINGERS or NON_FINGER.
    void onFingerCount(String state);
}
