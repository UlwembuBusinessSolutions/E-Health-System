package co.ehealth.scanneragent.web;

import co.ehealth.scanneragent.config.AgentProperties;
import co.ehealth.scanneragent.driver.ScannerDriver;
import co.ehealth.scanneragent.status.ScannerStatusMonitor;
import co.ehealth.scanneragent.status.ScannerStatusMonitor.State;
import co.ehealth.scanneragent.status.ScannerStatusMonitor.Status;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

// The web app, the test page and the install/test scripts all call this before
// offering a capture, so they can say "scanner program not running" or "plug the
// scanner in" instead of failing mid-capture.
@RestController
public class HealthController {

    private final AgentProperties props;
    private final ScannerDriver driver;
    private final ScannerStatusMonitor monitor;

    public HealthController(AgentProperties props, ScannerDriver driver, ScannerStatusMonitor monitor) {
        this.props = props;
        this.driver = driver;
        this.monitor = monitor;
    }

    public record HealthResponse(String agentVersion, String stationId, boolean deviceConnected,
                                 String deviceModel, boolean busy, String problem) {
    }

    @GetMapping("/v1/health")
    public HealthResponse health() {
        // Fresh unless a capture is using the scanner right now.
        Status status = driver.isBusy() ? monitor.current() : monitor.check();
        return new HealthResponse(AgentProperties.VERSION, props.stationId(), status.state() == State.CONNECTED,
                status.deviceModel(), driver.isBusy(), status.message());
    }
}
