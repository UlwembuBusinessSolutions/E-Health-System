package co.ehealth.scanneragent.capture;

import java.util.List;

import static co.ehealth.scanneragent.capture.FingerPosition.LEFT_INDEX;
import static co.ehealth.scanneragent.capture.FingerPosition.LEFT_LITTLE;
import static co.ehealth.scanneragent.capture.FingerPosition.LEFT_MIDDLE;
import static co.ehealth.scanneragent.capture.FingerPosition.LEFT_RING;
import static co.ehealth.scanneragent.capture.FingerPosition.LEFT_THUMB;
import static co.ehealth.scanneragent.capture.FingerPosition.RIGHT_INDEX;
import static co.ehealth.scanneragent.capture.FingerPosition.RIGHT_LITTLE;
import static co.ehealth.scanneragent.capture.FingerPosition.RIGHT_MIDDLE;
import static co.ehealth.scanneragent.capture.FingerPosition.RIGHT_RING;
import static co.ehealth.scanneragent.capture.FingerPosition.RIGHT_THUMB;

// The three 4-4-2 placements, plus one finger on its own for recaptures and for
// people who can't place a whole hand.
//
// platenOrder is the order the SDK hands segmented fingers back in: left to right
// across the glass, as the operator looks at it. Hands go down palm-first, so the
// right hand reads index..little and the left hand little..index; thumbs go down
// side by side, left thumb on the left. This is the one place that mapping lives:
// if a real Kojak ever labels fingers the wrong way round, it is fixed here.
public enum CaptureMode {
    RIGHT_FOUR(List.of(RIGHT_INDEX, RIGHT_MIDDLE, RIGHT_RING, RIGHT_LITTLE)),
    LEFT_FOUR(List.of(LEFT_LITTLE, LEFT_RING, LEFT_MIDDLE, LEFT_INDEX)),
    TWO_THUMBS(List.of(LEFT_THUMB, RIGHT_THUMB)),
    SINGLE(List.of(RIGHT_THUMB, RIGHT_INDEX, RIGHT_MIDDLE, RIGHT_RING, RIGHT_LITTLE,
            LEFT_THUMB, LEFT_INDEX, LEFT_MIDDLE, LEFT_RING, LEFT_LITTLE));

    private final List<FingerPosition> platenOrder;

    CaptureMode(List<FingerPosition> platenOrder) {
        this.platenOrder = platenOrder;
    }

    public List<FingerPosition> platenOrder() {
        return platenOrder;
    }

    public boolean isSlap() {
        return this != SINGLE;
    }
}
