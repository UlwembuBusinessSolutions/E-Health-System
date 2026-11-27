package co.ehealth.platform.visit;

import co.ehealth.platform.core.notification.SmsGateway;
import co.ehealth.platform.facility.Facility;
import co.ehealth.platform.facility.FacilityType;
import co.ehealth.platform.patient.Patient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class VisitSmsServiceTest {
    private static final Instant NOW = Instant.parse("2026-11-24T23:30:00Z");
    private final SmsGateway gateway = mock(SmsGateway.class);
    private final VisitRepository visits = mock(VisitRepository.class);
    private final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
    private final VisitSmsService service = new VisitSmsService(gateway, visits, Clock.fixed(NOW, ZoneOffset.UTC), transactions);
    private final Patient patient = mock(Patient.class);
    private final QueueToken token = mock(QueueToken.class);
    private final Facility facility = new Facility("Karen Park Clinic", "KPC", FacilityType.CLINIC);
    private Visit visit;

    @BeforeEach
    void setUp() {
        visit = new Visit(UUID.randomUUID(), UUID.randomUUID(), VisitType.NEW, "GENERAL", NOW, UUID.randomUUID());
        visit.assignNumber("VST261125-03");
        ReflectionTestUtils.setField(visit, "id", UUID.randomUUID());
        when(patient.getContactNumber()).thenReturn("082 123 4567");
        when(token.getTokenCode()).thenReturn("A004");
        when(visits.findForSms(visit.getId())).thenReturn(Optional.of(visit));
        when(transactions.getTransaction(any())).thenAnswer(inv -> new SimpleTransactionStatus());
        when(gateway.send(anyString(), anyString())).thenReturn(SmsGateway.Result.SENT);
        TransactionSynchronizationManager.initSynchronization();
    }

    @AfterEach
    void clearSynchronization() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) TransactionSynchronizationManager.clearSynchronization();
    }

    private void commit() {
        TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
        TransactionSynchronizationManager.clearSynchronization();
    }

    @Test
    void sendsVisitNumberAfterCommitWithLocalDateAndPersistsTheOutcome() {
        service.schedule(visit, patient, facility, token);
        assertEquals(VisitSmsStatus.PENDING, visit.getSmsStatus());
        verifyNoInteractions(gateway);
        commit();
        verify(gateway).send(eq("+27821234567"), eq("Welcome to Karen Park Clinic.\nVisit number: VST261125-03\nQueue token: A004\n25 Nov 2026, 01:30\nPlease keep this message for your visit. Thank you."));
        verify(transactions).getTransaction(argThat(def -> def.getPropagationBehavior() == TransactionDefinition.PROPAGATION_REQUIRES_NEW));
        verify(transactions).commit(any());
        verify(visits).save(visit);
        assertEquals(VisitSmsStatus.SENT, visit.getSmsStatus());
        assertEquals(NOW, visit.getSmsAttemptedAt());
        var response = VisitController.VisitResponse.from(visit);
        assertEquals(VisitSmsStatus.SENT, response.smsStatus());
        assertEquals("+27821234567", response.smsMobileNumber());
    }

    @Test
    void rollbackNeverSendsAnSms() {
        service.schedule(visit, patient, facility, token);
        TransactionSynchronizationManager.getSynchronizations()
                .forEach(sync -> sync.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));
        verifyNoInteractions(gateway, transactions);
    }

    @Test
    void reusingTheSameVisitDoesNotSendAgain() {
        service.schedule(visit, patient, facility, token);
        service.schedule(visit, patient, facility, token);
        assertEquals(1, TransactionSynchronizationManager.getSynchronizations().size());
        commit();
        service.schedule(visit, patient, facility, token);
        verify(gateway, times(1)).send(anyString(), anyString());
    }

    @Test
    void anAlreadyProcessedVisitLoadedByTheWorkerIsNotSentAgain() {
        service.schedule(visit, patient, facility, token);
        // Another callback has already processed the persisted row by the time the lock is acquired.
        visit.recordSms("+27821234567", VisitSmsStatus.SENT, NOW);
        commit();
        verifyNoInteractions(gateway);
        verify(visits, never()).save(any());
    }

    @ParameterizedTest
    @EnumSource(value = SmsGateway.Result.class, names = {"FAILED", "NOT_CONFIGURED"})
    void unsuccessfulSendStillRecordsAnOutcomeWithoutThrowing(SmsGateway.Result result) {
        when(gateway.send(anyString(), anyString())).thenReturn(result);
        service.schedule(visit, patient, facility, token);
        assertDoesNotThrow(this::commit);
        assertEquals(VisitSmsStatus.valueOf(result.name()), visit.getSmsStatus());
        verify(visits).save(visit);
    }

    @Test
    void unexpectedProviderFailureIsRecordedAndNotRetried() {
        when(gateway.send(anyString(), anyString())).thenThrow(new IllegalStateException("provider unavailable"));
        service.schedule(visit, patient, facility, token);
        commit();
        assertEquals(VisitSmsStatus.FAILED, visit.getSmsStatus());
        service.schedule(visit, patient, facility, token);
        verify(gateway, times(1)).send(anyString(), anyString());
    }

    @Test
    void missingMobileSkipsSendingAndExplainsWhy() {
        when(patient.getContactNumber()).thenReturn(null);
        service.schedule(visit, patient, facility, token);
        assertEquals(VisitSmsStatus.NO_MOBILE_NUMBER, visit.getSmsStatus());
        assertTrue(TransactionSynchronizationManager.getSynchronizations().isEmpty());
        verifyNoInteractions(gateway);
    }

    @Test
    void landlineOrMalformedNumberDoesNotPreventVisitCreation() {
        when(patient.getContactNumber()).thenReturn("0121234567");
        assertDoesNotThrow(() -> service.schedule(visit, patient, facility, token));
        assertEquals(VisitSmsStatus.INVALID_MOBILE_NUMBER, visit.getSmsStatus());
        assertNull(visit.getSmsMobileNumber());
        verifyNoInteractions(gateway);
    }
}
