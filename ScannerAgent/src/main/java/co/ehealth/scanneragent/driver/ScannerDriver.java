package co.ehealth.scanneragent.driver;

import co.ehealth.scanneragent.capture.CaptureRequest;
import co.ehealth.scanneragent.capture.CaptureResult;
import co.ehealth.scanneragent.capture.ScanException;
import co.ehealth.scanneragent.capture.ScanListener;

import java.util.concurrent.atomic.AtomicBoolean;

// The only scanner-specific seam in the agent: the WebSocket protocol, the web
// app and the backend never know which scanner sits behind it.
public interface ScannerDriver extends AutoCloseable {

    String model();

    boolean isConnected();

    // Why the scanner can't be used right now (SDK DLLs missing, driver not
    // installed...), or null when nothing is wrong. Surfaced on /v1/health.
    String problem();

    boolean isBusy();

    // Gets a connected scanner ready ahead of the first capture. Throws when the
    // scanner is plugged in but can't actually be used.
    default void warmUp() throws ScanException {
    }

    CaptureResult capture(CaptureRequest request, ScanListener listener, AtomicBoolean cancelled)
            throws ScanException;

    @Override
    default void close() {
    }
}
