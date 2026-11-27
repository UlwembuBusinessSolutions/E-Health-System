package co.ehealth.platform.core.notification;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Patient-facing messages intentionally contain no diagnoses, ID numbers or clinical details. */
public final class SmsMessageTemplates {
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("dd MMM yyyy, HH:mm", Locale.ENGLISH);

    private SmsMessageTemplates() {}

    public static String manualToken(String facilityName, String tokenCode, Instant issuedAt, String timezone) {
        return "Welcome to %s.\nYour queue token: %s\n%s\nPlease keep your token and wait to be called. Thank you."
                .formatted(name(facilityName), tokenCode, localTime(issuedAt, timezone));
    }

    public static String visit(String facilityName, String visitNumber, String tokenCode, Instant visitAt, String timezone) {
        return "Welcome to %s.\nVisit number: %s\nQueue token: %s\n%s\nPlease keep this message for your visit. Thank you."
                .formatted(name(facilityName), visitNumber, tokenCode, localTime(visitAt, timezone));
    }

    private static String name(String facilityName) {
        return facilityName.trim().replaceAll("\\s+", " ");
    }

    private static String localTime(Instant instant, String timezone) {
        return DATE_TIME.format(instant.atZone(ZoneId.of(timezone)));
    }
}
