package co.ehealth.scanneragent.config;

import co.ehealth.scanneragent.driver.IbScanDriver;
import co.ehealth.scanneragent.driver.MockScannerDriver;
import co.ehealth.scanneragent.driver.ScannerDriver;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class DriverConfig {

    @Bean(destroyMethod = "close")
    public ScannerDriver scannerDriver(AgentProperties props) {
        String driver = props.driver() == null ? "mock" : props.driver().trim().toLowerCase();
        return switch (driver) {
            case "ibscan" -> new IbScanDriver(props);
            case "mock" -> new MockScannerDriver(props);
            default -> throw new IllegalStateException("Unknown agent.driver '" + driver + "' (use ibscan or mock)");
        };
    }
}
