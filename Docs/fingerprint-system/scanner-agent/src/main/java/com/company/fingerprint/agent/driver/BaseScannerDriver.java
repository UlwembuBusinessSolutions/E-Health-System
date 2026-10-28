package com.company.fingerprint.agent.driver;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;

/** Handles the "one scan at a time" rule so vendor drivers only implement doCapture(). */
public abstract class BaseScannerDriver implements ScannerDriver {

    private final AtomicBoolean busy = new AtomicBoolean(false);

    @Override
    public boolean isBusy() {
        return busy.get();
    }

    @Override
    public final CaptureResult capture(Duration timeout, ScanListener listener, AtomicBoolean cancelled)
            throws ScanException {
        if (!busy.compareAndSet(false, true)) {
            throw new ScanException(ScanError.BUSY, "Scanner is already capturing");
        }
        try {
            if (!isConnected()) {
                throw new ScanException(ScanError.NO_DEVICE, "Scanner not connected");
            }
            return doCapture(timeout, listener, cancelled);
        } finally {
            busy.set(false);
        }
    }

    protected abstract CaptureResult doCapture(Duration timeout, ScanListener listener, AtomicBoolean cancelled)
            throws ScanException;
}
