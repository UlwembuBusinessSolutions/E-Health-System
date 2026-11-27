package co.ehealth.platform.visit;

import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.core.notification.SmsGateway;
import co.ehealth.platform.facility.FacilityRepository;
import co.ehealth.platform.facility.FacilityService;
import co.ehealth.platform.identity.PermissionService;
import co.ehealth.platform.patient.PatientClinicService;
import co.ehealth.platform.patient.PatientService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PharmacyRecallTest {
    private static final Instant ISSUED = Instant.parse("2026-11-25T21:00:00Z");
    private static final Instant FIRST_CALL = Instant.parse("2026-11-25T21:30:00Z");
    private static final Instant NOW = Instant.parse("2026-11-26T05:00:00Z");
    private final UUID visitId = UUID.randomUUID();
    private final UUID staffId = UUID.randomUUID();
    private final QueueTokenRepository tokens = mock(QueueTokenRepository.class);
    private final QueueTokenEventRepository events = mock(QueueTokenEventRepository.class);
    private final AuditLogService audit = mock(AuditLogService.class);
    private final QueueService queue = new QueueService(tokens, events, mock(QueueTokenIntakeRepository.class),
            mock(VisitRepository.class), mock(PatientService.class), audit, Clock.fixed(NOW, ZoneOffset.UTC),
            mock(PermissionService.class), mock(FacilityRepository.class), mock(FacilityService.class),
            mock(SmsGateway.class), mock(PatientClinicService.class), TestStreams.service(), mock(VisitSmsService.class));

    private QueueToken ticket(TokenType type) {
        QueueToken token = new QueueToken(visitId, UUID.randomUUID(), TestStreams.GENERAL, type,
                12, TokenPriority.NORMAL, false, ISSUED, staffId);
        ReflectionTestUtils.setField(token, "id", UUID.randomUUID());
        when(tokens.findFirstByVisitIdOrderByIssuedAtDesc(visitId)).thenReturn(Optional.of(token));
        return token;
    }

    private List<QueueTokenEvent> capturedEvents(int count) {
        var captured = ArgumentCaptor.forClass(QueueTokenEvent.class);
        verify(events, times(count)).save(captured.capture());
        return captured.getAllValues();
    }

    @Test
    void firstCallMovesTheWaitingPharmacyTicketToCalled() {
        QueueToken token = ticket(TokenType.PHARMACY);

        assertSame(token, queue.callAtPharmacy(visitId, staffId).orElseThrow());

        assertEquals(TokenStatus.CALLED, token.getStatus());
        assertEquals(NOW, token.getCalledAt());
        QueueTokenEvent event = capturedEvents(1).getFirst();
        assertEquals(TokenStatus.ISSUED, event.getFromStatus());
        assertEquals(TokenStatus.CALLED, event.getToStatus());
        verify(tokens).save(token);
    }

    @Test
    void repeatedPharmacyCallsKeepTheOriginalCallTimeAndRecordEachRecall() {
        QueueToken token = ticket(TokenType.PHARMACY);
        token.call(FIRST_CALL);

        assertSame(token, queue.callAtPharmacy(visitId, staffId).orElseThrow());
        assertSame(token, queue.callAtPharmacy(visitId, staffId).orElseThrow());

        assertEquals(TokenStatus.CALLED, token.getStatus());
        assertEquals(FIRST_CALL, token.getCalledAt());
        assertEquals(ISSUED, token.getIssuedAt());
        assertEquals("P012", token.getTokenCode());
        assertEquals(visitId, token.getVisitId());
        for (QueueTokenEvent event : capturedEvents(2)) {
            assertEquals(QueueTokenEventType.CALLED, event.getEventType());
            assertEquals(TokenStatus.CALLED, event.getFromStatus());
            assertEquals(TokenStatus.CALLED, event.getToStatus());
            assertEquals("Recalled to the pharmacy counter", event.getReasonNote());
            assertEquals(staffId, event.getPerformedByUserId());
            assertEquals(NOW, event.getOccurredAt());
        }
        verify(tokens, never()).save(any());
        verify(audit, times(2)).append(staffId, token.getFacilityId(), "QUEUE_TOKEN_RECALLED", "QueueToken",
                token.getId().toString(), null, null);
    }

    @Test
    void aMissedPatientCanBeCalledAgainAtThePharmacy() {
        QueueToken token = ticket(TokenType.PHARMACY);
        token.call(FIRST_CALL);
        token.markMissed(FIRST_CALL.plusSeconds(60));

        queue.callAtPharmacy(visitId, staffId);

        assertEquals(TokenStatus.CALLED, token.getStatus());
        assertEquals(NOW, token.getCalledAt());
        assertNull(token.getMissedAt());
        assertEquals(List.of(QueueTokenEventType.REACTIVATED, QueueTokenEventType.CALLED),
                capturedEvents(2).stream().map(QueueTokenEvent::getEventType).toList());
    }

    @ParameterizedTest
    @EnumSource(value = TokenStatus.class, names = {"COMPLETED", "CANCELLED"})
    void closedTicketsCannotBeRecalled(TokenStatus closed) {
        QueueToken token = ticket(TokenType.PHARMACY);
        token.call(FIRST_CALL);
        if (closed == TokenStatus.COMPLETED) token.complete(FIRST_CALL.plusSeconds(60));
        else token.cancel(FIRST_CALL.plusSeconds(60), "Returned to clinic", staffId);

        assertTrue(queue.callAtPharmacy(visitId, staffId).isEmpty());

        assertEquals(closed, token.getStatus());
        verify(tokens, never()).save(any());
        verifyNoInteractions(events, audit);
    }

    @Test
    void pharmacyCannotRecallAClinicTicket() {
        QueueToken token = ticket(TokenType.STANDARD);
        token.call(FIRST_CALL);
        assertTrue(queue.callAtPharmacy(visitId, staffId).isEmpty());
        assertEquals(FIRST_CALL, token.getCalledAt());
        verifyNoInteractions(events, audit);
    }

    @Test
    void missingPharmacyTicketDoesNotCreateOne() {
        assertTrue(queue.callAtPharmacy(visitId, staffId).isEmpty());
        verify(tokens, never()).save(any());
        verifyNoInteractions(events, audit);
    }
}
