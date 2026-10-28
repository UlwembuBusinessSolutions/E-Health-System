package co.ehealth.scanneragent.capture;

import java.util.List;

// slapPng is a downscaled copy of the whole placement, for the review screen only;
// fingers carry the full-resolution segmented images that actually get stored.
public record CaptureResult(byte[] slapPng, List<CapturedFinger> fingers, String deviceModel) {

    public record CapturedFinger(FingerPosition position, byte[] png, int width, int height, int dpi,
                                 int nfiq2, Liveness liveness) {
    }

    public enum Liveness {
        LIVE,
        FAKE,
        NOT_CHECKED
    }
}
