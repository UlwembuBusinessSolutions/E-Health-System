package co.ehealth.platform.visit;

import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.core.notification.SmsGateway;
import co.ehealth.platform.facility.Facility;
import co.ehealth.platform.facility.FacilityRepository;
import co.ehealth.platform.facility.FacilityService;
import co.ehealth.platform.facility.FacilityType;
import co.ehealth.platform.identity.PermissionService;
import co.ehealth.platform.patient.PatientClinicService;
import co.ehealth.platform.patient.PatientService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class QueueOvernightTest {
    // Just after midnight in Johannesburg, while UTC still says November 25.
    private static final Instant NOW = Instant.parse("2026-11-25T22:05:00Z");
    private static final Instant ARRIVED = Instant.parse("2026-11-25T21:50:00Z");
    private static final Instant END = Instant.parse("2026-11-26T22:00:00Z");
    private final UUID facilityId = UUID.randomUUID();
    private final UUID staff = UUID.randomUUID();
    private final QueueTokenRepository tokens = mock(QueueTokenRepository.class);
    private final QueueTokenIntakeRepository intakes = mock(QueueTokenIntakeRepository.class);
    private final FacilityRepository facilities = mock(FacilityRepository.class);
    private final QueueService service = new QueueService(tokens, mock(QueueTokenEventRepository.class), intakes,
            mock(VisitRepository.class), mock(PatientService.class), mock(AuditLogService.class),
            Clock.fixed(NOW, ZoneOffset.UTC), mock(PermissionService.class), facilities,
            mock(FacilityService.class), mock(SmsGateway.class), mock(PatientClinicService.class),
            TestStreams.service(), mock(VisitSmsService.class));

    @BeforeEach
    void setup() {
        Facility facility = new Facility("Night clinic", "NIGHT", FacilityType.CLINIC);
        when(facilities.findById(facilityId)).thenReturn(Optional.of(facility));
    }

    private QueueToken overnight() {
        QueueToken token = new QueueToken(null, facilityId, TestStreams.GENERAL, TokenType.STANDARD,
                1, TokenPriority.NORMAL, true, ARRIVED, staff);
        ReflectionTestUtils.setField(token, "id", UUID.randomUUID());
        when(tokens.findById(token.getId())).thenReturn(Optional.of(token));
        return token;
    }

    @Test
    void liveQueueIncludesOvernightWalkInsUsingFacilityMidnightAndAppliesFilters() {
        QueueToken token = overnight();
        when(tokens.findFacilityQueue(facilityId, Instant.parse("2026-11-25T22:00:00Z"), END, true))
                .thenReturn(List.of(token));

        var result = service.listQueueView(facilityId, "A001", Set.of(TokenStatus.ISSUED), null,
                QueueLane.REGISTRATION, null, 0, 25);

        assertEquals(List.of(token), result.items().stream().map(QueueService.QueueEntryView::token).toList());
        assertEquals(LocalDate.of(2026, 11, 26), result.today());
        assertEquals(result.today(), result.date());
        assertEquals("Africa/Johannesburg", result.timezone());
        assertEquals(1, result.totalElements());
    }

    @Test
    void historicalDateUsesExactIssueDayWithoutCarryForward() {
        service.listQueueView(facilityId, null, null, null, null, LocalDate.of(2026, 11, 25), 0, 25);
        verify(tokens).findFacilityQueue(facilityId, Instant.parse("2026-11-24T22:00:00Z"),
                Instant.parse("2026-11-25T22:00:00Z"), false);
    }

    @Test
    void callNextCanClaimLastNightsTicketWithoutReissuingIt() {
        QueueToken token = overnight();
        when(tokens.claimNextCallable(facilityId, END, "REGISTRATION")).thenReturn(Optional.of(token));
        var result = service.callNext(facilityId, QueueLane.REGISTRATION, staff);
        assertEquals(token.getId(), result.token().getId());
        assertEquals(TokenStatus.CALLED, token.getStatus());
        assertEquals(NOW, token.getCalledAt());
        assertEquals(ARRIVED, token.getIssuedAt());
    }

    @Test
    void specificOvernightTicketCanBeCalledAndCompletedInTheMorning() {
        QueueToken token = overnight();
        when(tokens.findCallableQueue(facilityId, END)).thenReturn(List.of(token));
        service.callToken(token.getId(), null, null, staff);
        service.complete(token.getId(), staff);
        assertEquals(TokenStatus.COMPLETED, token.getStatus());
        assertEquals(NOW, token.getCompletedAt());
        assertEquals(ARRIVED, token.getIssuedAt());
    }

    @Test
    void missedOvernightTicketCanReturnToTheQueue() {
        QueueToken token = overnight();
        token.call(ARRIVED.plusSeconds(60));
        token.markMissed(ARRIVED.plusSeconds(120));
        service.reactivate(token.getId(), QueueActionReason.RETURNED_AFTER_MISSED_CALL, null, staff);
        assertEquals(TokenStatus.ISSUED, token.getStatus());
        assertEquals(ARRIVED, token.getIssuedAt());
    }

    @Test
    void cancelledHistoricalTicketCannotBeReopened() {
        QueueToken token = overnight();
        token.cancel(ARRIVED.plusSeconds(60), "Patient left", staff);
        assertThrows(InvalidTokenTransitionException.class, () -> service.reactivate(token.getId(),
                QueueActionReason.RETURNED_AFTER_MISSED_CALL, null, staff));
        assertEquals(TokenStatus.CANCELLED, token.getStatus());
    }
}
