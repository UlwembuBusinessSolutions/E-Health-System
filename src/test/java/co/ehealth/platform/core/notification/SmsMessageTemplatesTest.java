package co.ehealth.platform.core.notification;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

class SmsMessageTemplatesTest {
    @Test
    void manualTokenUsesLocalDateAndTheQueueReference() {
        String message = SmsMessageTemplates.manualToken("Karen Park\nClinic", "A004",
                Instant.parse("2026-11-24T23:30:00Z"), "Africa/Johannesburg");
        assertTrue(message.startsWith("Welcome to Karen Park Clinic."));
        assertTrue(message.contains("Your queue token: A004"));
        assertTrue(message.contains("25 Nov 2026, 01:30"));
        assertTrue(message.endsWith("Please keep your token and wait to be called. Thank you."));
        assertFalse(message.contains("Visit number:"));
    }
}
