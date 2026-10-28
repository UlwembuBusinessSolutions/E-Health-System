package co.ehealth.scanneragent;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling
public class AgentApplication {

    public static void main(String[] args) {
        SpringApplication app = new SpringApplication(AgentApplication.class);
        // Spring Boot defaults to headless, which would rule out the Windows tray
        // icon and its "scanner connected" pop-ups (status/TrayNotifier). Where
        // there's no desktop at all, TrayNotifier simply stays off.
        app.setHeadless(false);
        app.run(args);
    }
}
