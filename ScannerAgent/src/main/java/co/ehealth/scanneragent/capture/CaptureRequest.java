package co.ehealth.scanneragent.capture;

import java.time.Duration;
import java.util.List;

// fingers is what the scanner should find on the glass, already in platen order.
// For a slap it is the mode's full platenOrder minus any finger the operator has
// marked missing; for SINGLE it is exactly one finger.
public record CaptureRequest(CaptureMode mode, List<FingerPosition> fingers, Duration timeout) {

    public static CaptureRequest of(CaptureMode mode, List<FingerPosition> skip, FingerPosition single,
                                    Duration timeout) throws ScanException {
        List<FingerPosition> fingers;
        if (mode == CaptureMode.SINGLE) {
            if (single == null) {
                throw new ScanException(ScanError.BAD_REQUEST, "Say which finger to capture.");
            }
            fingers = List.of(single);
        } else {
            fingers = mode.platenOrder().stream().filter(f -> !skip.contains(f)).toList();
            if (fingers.isEmpty()) {
                throw new ScanException(ScanError.BAD_REQUEST, "Every finger in this placement is marked missing.");
            }
        }
        return new CaptureRequest(mode, fingers, timeout);
    }

    // True when a slap is short of fingers the operator already knows are
    // missing, so the scanner must accept fewer fingers than the slap normally holds.
    public boolean isPartialSlap() {
        return mode.isSlap() && fingers.size() < mode.platenOrder().size();
    }
}
