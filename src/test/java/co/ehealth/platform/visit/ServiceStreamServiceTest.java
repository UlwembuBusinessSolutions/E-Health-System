package co.ehealth.platform.visit;

import co.ehealth.platform.core.audit.AuditLogService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

// Settings -> Streams (ServiceStreamService).
class ServiceStreamServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-17T08:00:00Z");

    private final ServiceStreamRepository streams = mock(ServiceStreamRepository.class);
    private final ServiceSubStreamRepository subStreams = mock(ServiceSubStreamRepository.class);
    private final ServiceStreamService service = new ServiceStreamService(streams, subStreams,
            mock(AuditLogService.class), Clock.fixed(NOW, ZoneOffset.UTC));

    private final List<ServiceStream> stored = new ArrayList<>();

    @BeforeEach
    void setUp() {
        stored.add(stream("GENERAL", "Acute Episodic Care", "A"));
        stored.add(stream("CHRONIC_CARE", "Chronic Care", "C"));
        when(streams.findAll()).thenAnswer(inv -> List.copyOf(stored));
        when(streams.findById(anyString())).thenAnswer(inv -> stored.stream()
                .filter(s -> s.getCode().equals(inv.getArgument(0))).findFirst());
        when(streams.existsById(anyString())).thenAnswer(inv -> stored.stream()
                .anyMatch(s -> s.getCode().equals(inv.getArgument(0))));
        when(streams.findByNameIgnoreCase(anyString())).thenAnswer(inv -> stored.stream()
                .filter(s -> s.getName().equalsIgnoreCase(inv.getArgument(0))).findFirst());
        when(streams.findFirstByActiveTrueAndTicketLetter(anyString())).thenAnswer(inv -> stored.stream()
                .filter(s -> s.isActive() && s.getTicketLetter().equals(inv.getArgument(0))).findFirst());
        when(streams.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(subStreams.save(any())).thenAnswer(inv -> {
            ServiceSubStream s = inv.getArgument(0);
            if (s.getId() == null) {
                ReflectionTestUtils.setField(s, "id", UUID.randomUUID());
            }
            return s;
        });
    }

    private static ServiceStream stream(String code, String name, String letter) {
        return new ServiceStream(code, name, null, letter, "#2563EB", 1, NOW);
    }

    private static ServiceStreamService.StreamInput input(String name, String letter) {
        return new ServiceStreamService.StreamInput(name, null, letter, "#7c3aed", null, null);
    }

    @Test
    void aNewStreamGetsAFixedCodeFromItsName() {
        ServiceStream created = service.create(input("  Mental Health   Services ", "x"), UUID.randomUUID());

        assertEquals("MENTAL_HEALTH_SERVICES", created.getCode());
        assertEquals("Mental Health Services", created.getName());
        assertEquals("X", created.getTicketLetter());
        assertEquals("#7C3AED", created.getColour());
        assertTrue(created.isActive());
    }

    @Test
    void twoStreamsInUseCantShareATicketLetterAndPIsThePharmacys() {
        var e = assertThrows(InvalidServiceStreamException.class,
                () -> service.create(input("Mental Health", "c"), UUID.randomUUID()));
        assertTrue(e.getMessage().contains("Chronic Care already prints the letter C"));
        assertThrows(InvalidServiceStreamException.class,
                () -> service.create(input("Mental Health", "P"), UUID.randomUUID()));
        assertThrows(InvalidServiceStreamException.class,
                () -> service.create(input("Mental Health", "MH"), UUID.randomUUID()));
    }

    @Test
    void streamNamesAreUniqueWhateverTheCase() {
        var e = assertThrows(InvalidServiceStreamException.class,
                () -> service.create(input("chronic care", "K"), UUID.randomUUID()));
        assertTrue(e.getMessage().contains("already a stream called Chronic Care"));
    }

    @Test
    void renamingKeepsTheCodeAndALetterFreedBySwitchingOffCanBeReused() {
        service.update("CHRONIC_CARE", new ServiceStreamService.StreamInput("Chronic Diseases", null, "C", "#7C3AED",
                null, false), UUID.randomUUID());
        ServiceStream chronic = stored.get(1);
        assertEquals("CHRONIC_CARE", chronic.getCode());
        assertEquals("Chronic Diseases", chronic.getName());

        ServiceStream reused = service.create(input("Child Health", "C"), UUID.randomUUID());
        assertEquals("C", reused.getTicketLetter());
    }

    @Test
    void theLastStreamInUseCantBeSwitchedOff() {
        stored.get(1).update("Chronic Care", null, "C", "#7C3AED", 2, false, NOW);

        var e = assertThrows(InvalidServiceStreamException.class, () -> service.update("GENERAL",
                new ServiceStreamService.StreamInput("Acute Episodic Care", null, "A", "#2563EB", null, false),
                UUID.randomUUID()));
        assertTrue(e.getMessage().contains("at least one stream"));
    }

    @Test
    void aSwitchedOffStreamIsntOfferedForNewVisits() {
        stored.get(1).update("Chronic Care", null, "C", "#7C3AED", 2, false, NOW);

        var e = assertThrows(InvalidServiceStreamException.class, () -> service.requireActive("CHRONIC_CARE"));
        assertTrue(e.getMessage().contains("switched off"));
        assertSame(stored.get(0), service.requireActive("GENERAL"));
    }

    @Test
    void aVisitsSubStreamMustBeOneOfItsStreamsAndSwitchedOn() {
        ServiceStream chronic = stored.get(1);
        ServiceSubStream hypertension = withId(new ServiceSubStream("CHRONIC_CARE", "Hypertension", 1, NOW));
        ServiceSubStream minorAilments = withId(new ServiceSubStream("GENERAL", "Minor Ailments", 1, NOW));
        ServiceSubStream asthma = withId(new ServiceSubStream("CHRONIC_CARE", "Asthma", 2, NOW));
        asthma.update("Asthma", 2, false, NOW);
        for (ServiceSubStream s : List.of(hypertension, minorAilments, asthma)) {
            when(subStreams.findById(s.getId())).thenReturn(Optional.of(s));
        }
        when(subStreams.existsByStreamCodeAndActiveTrue("CHRONIC_CARE")).thenReturn(true);

        assertSame(hypertension, service.requireSubStreamFor(chronic, hypertension.getId()));
        assertTrue(assertThrows(InvalidServiceStreamException.class,
                () -> service.requireSubStreamFor(chronic, null)).getMessage().contains("Choose the sub-stream"));
        assertTrue(assertThrows(InvalidServiceStreamException.class,
                () -> service.requireSubStreamFor(chronic, minorAilments.getId())).getMessage()
                .contains("isn't a sub-stream of Chronic Care"));
        assertThrows(InvalidServiceStreamException.class, () -> service.requireSubStreamFor(chronic, asthma.getId()));
        // A stream without sub-streams takes none.
        assertNull(service.requireSubStreamFor(stored.get(0), null));
    }

    @Test
    void subStreamNamesAreUniqueWithinTheirStream() {
        ServiceSubStream hypertension = withId(new ServiceSubStream("CHRONIC_CARE", "Hypertension", 1, NOW));
        when(subStreams.findByStreamCodeAndNameIgnoreCase("CHRONIC_CARE", "hypertension"))
                .thenReturn(Optional.of(hypertension));

        assertThrows(InvalidServiceStreamException.class, () -> service.createSubStream("CHRONIC_CARE",
                new ServiceStreamService.SubStreamInput("hypertension", null, null), UUID.randomUUID()));
        ServiceSubStream created = service.createSubStream("CHRONIC_CARE",
                new ServiceStreamService.SubStreamInput("Kidney Disease", null, null), UUID.randomUUID());
        assertEquals("CHRONIC_CARE", created.getStreamCode());
        assertEquals("Kidney Disease", created.getName());
    }

    private static ServiceSubStream withId(ServiceSubStream s) {
        ReflectionTestUtils.setField(s, "id", UUID.randomUUID());
        return s;
    }
}
