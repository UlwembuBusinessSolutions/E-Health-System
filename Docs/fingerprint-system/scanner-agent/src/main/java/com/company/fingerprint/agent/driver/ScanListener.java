package com.company.fingerprint.agent.driver;

/** Live updates during a capture; the WebSocket handler forwards these to the browser. */
public interface ScanListener {
    void onStatus(ScanState state);
    void onQuality(int score, boolean ok, String message);
}
