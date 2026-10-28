package com.company.fingerprint.agent.driver;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The only thing that knows about the scanner vendor.
 *
 * Swap scanners by writing a new implementation; the WebSocket protocol,
 * the backend and React stay exactly the same.
 */
public interface ScannerDriver extends AutoCloseable {

    /** Human-readable model name, shown in the health check. */
    String model();

    /** True if the scanner is plugged in and the SDK can talk to it. */
    boolean isConnected();

    /** True while a capture is in progress (one scan at a time per scanner). */
    boolean isBusy();

    /**
     * Wait for a finger and capture it.
     *
     * @param timeout   give up after this long (ScanException TIMEOUT)
     * @param listener  receives live status updates to forward to the browser
     * @param cancelled set to true by the caller to abort (ScanException CANCELLED)
     */
    CaptureResult capture(Duration timeout, ScanListener listener, AtomicBoolean cancelled) throws ScanException;

    @Override
    default void close() {}
}
