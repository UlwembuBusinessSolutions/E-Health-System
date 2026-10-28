package com.company.fingerprint;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * Fingerprint backend, running on the local server.
 *
 *   POST   /api/v1/fingerprints/enroll         save a new fingerprint
 *   POST   /api/v1/fingerprints/verify         is this person who they say they are? (1:1)
 *   POST   /api/v1/fingerprints/identify       who is this? (1:N, e.g. attendance)
 *   GET    /api/v1/users/{userId}/fingerprints list a user's enrolled fingers
 *   DELETE /api/v1/fingerprints/{id}           remove a fingerprint (e.g. consent withdrawn)
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class FingerprintApplication {
    public static void main(String[] args) {
        SpringApplication.run(FingerprintApplication.class, args);
    }
}
