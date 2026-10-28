package com.company.fingerprint.agent;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * Fingerprint scanner agent.
 *
 * Installed on every reception PC that has a scanner. It listens ONLY on 127.0.0.1,
 * so it can be reached by the browser on the same PC and nothing else on the network.
 *
 *   GET  http://localhost:8099/v1/health   -> is the agent running / scanner plugged in?
 *   WS   ws://localhost:8099/v1/scan       -> capture a fingerprint with live status updates
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class AgentApplication {
    public static void main(String[] args) {
        SpringApplication.run(AgentApplication.class, args);
    }
}
