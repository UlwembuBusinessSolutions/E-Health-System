package co.ehealth.platform.visit;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

// The five streams V70 seeds, for tests that issue tickets or open visits
// without a database.
public final class TestStreams {

    public static final ServiceStream GENERAL = stream("GENERAL", "Acute Episodic Care", "A", 1);
    public static final ServiceStream CHRONIC_CARE = stream("CHRONIC_CARE", "Chronic Care", "C", 2);
    public static final ServiceStream MATERNAL_CHILD = stream("MATERNAL_CHILD", "Maternal and Child Health Services", "M", 3);
    public static final ServiceStream HEALTH_SUPPORT = stream("HEALTH_SUPPORT", "Health Support Services", "H", 4);
    public static final ServiceStream OCCUPATIONAL_HEALTH = stream("OCCUPATIONAL_HEALTH", "Occupational Health", "O", 5);

    private static final Map<String, ServiceStream> BY_CODE = Map.of(GENERAL.getCode(), GENERAL,
            CHRONIC_CARE.getCode(), CHRONIC_CARE, MATERNAL_CHILD.getCode(), MATERNAL_CHILD,
            HEALTH_SUPPORT.getCode(), HEALTH_SUPPORT, OCCUPATIONAL_HEALTH.getCode(), OCCUPATIONAL_HEALTH);

    private TestStreams() {
    }

    private static ServiceStream stream(String code, String name, String letter, int order) {
        return new ServiceStream(code, name, null, letter, "#2563EB", order, Instant.parse("2026-01-01T00:00:00Z"));
    }

    // A ServiceStreamService that knows the five streams, all switched on.
    public static ServiceStreamService service() {
        ServiceStreamService service = mock(ServiceStreamService.class);
        when(service.get(anyString())).thenAnswer(inv -> Optional.ofNullable(BY_CODE.get(inv.<String>getArgument(0)))
                .orElseThrow(ServiceStreamNotFoundException::new));
        when(service.requireActive(anyString())).thenAnswer(inv -> Optional
                .ofNullable(BY_CODE.get(inv.<String>getArgument(0)))
                .orElseThrow(() -> new InvalidServiceStreamException("That stream doesn't exist.")));
        when(service.ticketLetter(anyString())).thenAnswer(inv -> BY_CODE.get(inv.<String>getArgument(0)).getTicketLetter());
        return service;
    }
}
