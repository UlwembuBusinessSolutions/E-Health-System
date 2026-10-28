package co.ehealth.scanneragent.driver;

import co.ehealth.scanneragent.capture.CaptureRequest;
import co.ehealth.scanneragent.capture.CaptureResult;
import co.ehealth.scanneragent.capture.ScanError;
import co.ehealth.scanneragent.capture.ScanException;
import co.ehealth.scanneragent.capture.ScanListener;

import java.util.concurrent.atomic.AtomicBoolean;

// One capture at a time per scanner, whichever browser tab asks.
public abstract class BaseScannerDriver implements ScannerDriver {

    private final AtomicBoolean busy = new AtomicBoolean(false);

    @Override
    public boolean isBusy() {
        return busy.get();
    }

    @Override
    public final CaptureResult capture(CaptureRequest request, ScanListener listener, AtomicBoolean cancelled)
            throws ScanException {
        if (!busy.compareAndSet(false, true)) {
            throw new ScanException(ScanError.BUSY, "The scanner is already capturing in another window.");
        }
        try {
            if (!isConnected()) {
                String problem = problem();
                throw new ScanException(ScanError.NO_DEVICE,
                        problem != null ? problem : "No fingerprint scanner is plugged into this PC.");
            }
            return doCapture(request, listener, cancelled);
        } finally {
            busy.set(false);
        }
    }

    protected abstract CaptureResult doCapture(CaptureRequest request, ScanListener listener, AtomicBoolean cancelled)
            throws ScanException;
}
