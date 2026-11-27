package co.ehealth.platform.visit;

import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.core.notification.SmsGateway;
import co.ehealth.platform.facility.Facility;
import co.ehealth.platform.facility.FacilityRepository;
import co.ehealth.platform.facility.FacilityService;
import co.ehealth.platform.facility.FacilityType;
import co.ehealth.platform.identity.Gender;
import co.ehealth.platform.core.tenant.ModuleCode;
import co.ehealth.platform.identity.NotAuthorizedException;
import co.ehealth.platform.identity.PermissionLevel;
import co.ehealth.platform.identity.PermissionService;
import co.ehealth.platform.patient.CitizenshipStatus;
import co.ehealth.platform.patient.Patient;
import co.ehealth.platform.patient.PatientClinicService;
import co.ehealth.platform.patient.PatientService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

// Reception management -> Manual token (QueueService.createManualToken() and
// completeRegistration()).
class ManualTokenDeskTest {

    // A valid South African ID number: born 1980-01-01, male.
    private static final String SA_ID = "8001015009087";

    private final QueueTokenRepository tokens = mock(QueueTokenRepository.class);
    private final QueueTokenEventRepository events = mock(QueueTokenEventRepository.class);
    private final QueueTokenIntakeRepository intakes = mock(QueueTokenIntakeRepository.class);
    private final VisitRepository visits = mock(VisitRepository.class);
    private final PatientService patients = mock(PatientService.class);
    private final FacilityRepository facilities = mock(FacilityRepository.class);
    private final FacilityService facilityService = mock(FacilityService.class);
    private final SmsGateway sms = mock(SmsGateway.class);
    private final AtomicReference<Visit> lastVisit = new AtomicReference<>();
    private final PermissionService permissions = mock(PermissionService.class);

    private final PatientClinicService clinics = mock(PatientClinicService.class);
    private final VisitSmsService visitSms = mock(VisitSmsService.class);
    private final QueueService service = new QueueService(tokens, events, intakes, visits, patients,
            mock(AuditLogService.class), Clock.fixed(Instant.parse("2026-11-11T07:30:00Z"), ZoneOffset.UTC),
            permissions, facilities, facilityService, sms, clinics, TestStreams.service(), visitSms);

    private Facility clinic;
    private Facility pharmacy;
    private Patient nomvula;

    @BeforeEach
    void setUp() {
        clinic = withId(new Facility("Karen Park Clinic", "KPC", FacilityType.CLINIC));
        pharmacy = withId(new Facility("Karen Park Pharmacy", "KPP", FacilityType.PHARMACY));
        when(facilities.findById(clinic.getId())).thenReturn(Optional.of(clinic));
        when(facilities.findById(pharmacy.getId())).thenReturn(Optional.of(pharmacy));
        // These tests' clinic sends its patients to a separate pharmacy; the
        // self-dispensing tests below switch that off.
        when(facilityService.dispensingFacilityFor(clinic.getId())).thenReturn(pharmacy);

        nomvula = withId(new Patient("MPI-000123", "Nomvula", "Dube", LocalDate.of(1980, 1, 1), Gender.FEMALE,
                CitizenshipStatus.SA_CITIZEN, SA_ID, "1 Main Road", "0821234567", null, null, null, null, null,
                null, Instant.parse("2026-01-01T00:00:00Z")));
        when(patients.get(nomvula.getId())).thenReturn(nomvula);
        when(patients.findByIdNumber(anyString())).thenReturn(Optional.empty());

        // Three tokens already issued today for every letter, so the next is 004.
        when(tokens.countByFacilityIdAndTokenPrefixAndIssuedAtBetween(any(), anyString(), any(), any()))
                .thenReturn(3L);
        when(tokens.save(any())).thenAnswer(inv -> withIdIfMissing(inv.getArgument(0)));
        when(intakes.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(visits.save(any())).thenAnswer(inv -> {
            Visit visit = withIdIfMissing(inv.getArgument(0));
            lastVisit.set(visit);
            return visit;
        });
        when(visits.findById(any())).thenAnswer(inv -> Optional.ofNullable(lastVisit.get()));
    }

    private QueueService.ManualTokenCommand registered(QueueService.ManualTokenKind kind, String stream,
                                                       VisitReason reason, String sms) {
        return new QueueService.ManualTokenCommand(clinic.getId(), kind, nomvula.getId(), null, null, null, null,
                stream, reason, sms);
    }

    private QueueService.ManualTokenCommand walkIn(QueueService.ManualTokenKind kind, String idNumber) {
        return new QueueService.ManualTokenCommand(clinic.getId(), kind, null, "Thabo", "Mokoena", idNumber, null,
                "CHRONIC_CARE", VisitReason.NEW_PROBLEM, null);
    }

    @Test
    void registeredPatientJoinsTheirStreamLineWithTheStreamLetter() {
        var view = service.createManualToken(registered(QueueService.ManualTokenKind.STANDARD,
                "GENERAL", VisitReason.FOLLOW_UP, null), UUID.randomUUID());

        QueueToken token = view.token();
        assertEquals("A004", token.getTokenCode());
        assertEquals(clinic.getId(), token.getFacilityId());
        assertEquals(TokenType.STANDARD, token.getTokenType());
        assertEquals(TokenPriority.NORMAL, token.getPriority());
        assertTrue(token.isManual());
        assertNotNull(token.getVisitId());
        assertEquals(VisitType.FOLLOW_UP, lastVisit.get().getVisitType());
        assertEquals("GENERAL", lastVisit.get().getServiceStream());
        assertEquals("MPI-000123", view.patientMpi());
        assertFalse(view.intake().isWalkIn());
        assertNull(view.intake().getSmsStatus());
        verify(tokens).countByFacilityIdAndTokenPrefixAndIssuedAtBetween(eq(clinic.getId()), eq("A"), any(), any());
        verify(sms, never()).send(any(), any());
        // The clinic issuing the token is added to the patient's clinics (if it isn't already).
        verify(clinics).recordVisit(eq(nomvula.getId()), eq(clinic.getId()), any());
    }

    @Test
    void staffWithoutQueueManageRightsCanNotIssueOrRegisterTokens() {
        doThrow(new NotAuthorizedException(ModuleCode.RECQ, PermissionLevel.MANAGE))
                .when(permissions).requireAccess(ModuleCode.RECQ, PermissionLevel.MANAGE);

        assertThrows(NotAuthorizedException.class, () -> service.createManualToken(registered(
                QueueService.ManualTokenKind.STANDARD, "GENERAL", VisitReason.FOLLOW_UP, null),
                UUID.randomUUID()));
        assertThrows(NotAuthorizedException.class,
                () -> service.completeRegistration(UUID.randomUUID(), nomvula.getId(), UUID.randomUUID()));
        verify(tokens, never()).save(any());
        verify(visits, never()).save(any());
    }

    @Test
    void eachStreamNumbersItsOwnTickets() {
        var view = service.createManualToken(registered(QueueService.ManualTokenKind.STANDARD,
                "CHRONIC_CARE", VisitReason.ROUTINE_VISIT, null), UUID.randomUUID());

        assertEquals("C004", view.token().getTokenCode());
        verify(tokens).countByFacilityIdAndTokenPrefixAndIssuedAtBetween(eq(clinic.getId()), eq("C"), any(), any());
    }

    @Test
    void emergencyTokenGoesToTheFrontOfTheLine() {
        var view = service.createManualToken(registered(QueueService.ManualTokenKind.EMERGENCY,
                "GENERAL", VisitReason.NEW_PROBLEM, null), UUID.randomUUID());

        assertEquals(TokenPriority.EMERGENCY, view.token().getPriority());
        assertEquals("A004", view.token().getTokenCode());
    }

    @Test
    void pharmacyTokenGoesStraightToThePharmacyForMedicineCollection() {
        var view = service.createManualToken(registered(QueueService.ManualTokenKind.PHARMACY,
                "CHRONIC_CARE", VisitReason.FOLLOW_UP, null), UUID.randomUUID());

        QueueToken token = view.token();
        assertEquals("P004", token.getTokenCode());
        assertEquals(pharmacy.getId(), token.getFacilityId());
        assertEquals(TokenType.PHARMACY, token.getTokenType());
        assertEquals(pharmacy.getId(), lastVisit.get().getFacilityId());
        assertEquals(VisitReason.MEDICATION_COLLECTION, view.intake().getVisitReason());
        verify(tokens).countByFacilityIdAndTokenPrefixAndIssuedAtBetween(eq(pharmacy.getId()), eq("P"), any(), any());
    }

    @Test
    void walkInWaitsToRegisterWithBirthDateAndSexFromTheirIdNumber() {
        var view = service.createManualToken(walkIn(QueueService.ManualTokenKind.STANDARD, SA_ID),
                UUID.randomUUID());

        QueueToken token = view.token();
        assertTrue(token.isAwaitingRegistration());
        assertEquals("C004", token.getTokenCode());
        assertEquals(QueueLane.REGISTRATION, QueueLane.of(token));
        assertNull(view.patientId());
        assertNull(view.patientMpi());
        assertEquals("Thabo Mokoena", view.patientName());
        assertTrue(view.intake().isWalkIn());
        assertEquals(LocalDate.of(1980, 1, 1), view.intake().getWalkInDateOfBirth());
        assertEquals(Gender.MALE, view.intake().getWalkInGender());
        verify(visits, never()).save(any());
    }

    @Test
    void walkInWithoutAnIdNumberOnlyNeedsTheirNames() {
        var view = service.createManualToken(walkIn(QueueService.ManualTokenKind.EMERGENCY, " "),
                UUID.randomUUID());

        assertTrue(view.token().isAwaitingRegistration());
        assertEquals(TokenPriority.EMERGENCY, view.token().getPriority());
        assertNull(view.intake().getWalkInIdNumber());
    }

    @Test
    void walkInWhoIsAlreadyRegisteredIsSentToTheRegisteredPath() {
        when(patients.findByIdNumber(SA_ID)).thenReturn(Optional.of(nomvula));

        var error = assertThrows(InvalidManualTokenException.class,
                () -> service.createManualToken(walkIn(QueueService.ManualTokenKind.STANDARD, SA_ID),
                        UUID.randomUUID()));

        assertTrue(error.getMessage().contains("MPI-000123"));
        verify(tokens, never()).save(any());
    }

    @Test
    void aWalkInCollectingMedicineQueuesToRegisterFirst() {
        var view = service.createManualToken(walkIn(QueueService.ManualTokenKind.PHARMACY, SA_ID), UUID.randomUUID());

        QueueToken token = view.token();
        assertTrue(token.isAwaitingRegistration());
        assertEquals(clinic.getId(), token.getFacilityId());
        assertEquals(TokenType.STANDARD, token.getTokenType());
        assertTrue(view.intake().isToPharmacy());
        assertEquals(VisitReason.MEDICATION_COLLECTION, view.intake().getVisitReason());
    }

    @Test
    void onceRegisteredAMedicineCollectionWalkInMovesToThePharmacy() {
        QueueToken token = withIdIfMissing(new QueueToken(null, clinic.getId(), TestStreams.CHRONIC_CARE,
                TokenType.STANDARD, 5, TokenPriority.NORMAL, true, Instant.parse("2026-11-11T07:00:00Z"),
                UUID.randomUUID()));
        when(tokens.findById(token.getId())).thenReturn(Optional.of(token));
        when(intakes.findById(token.getId())).thenReturn(Optional.of(QueueTokenIntake.forWalkIn(token.getId(),
                VisitReason.MEDICATION_COLLECTION, "Nomvula", "Dube", SA_ID, null, null, true)));

        var view = service.completeRegistration(token.getId(), nomvula.getId(), UUID.randomUUID());

        assertEquals(TokenStatus.CANCELLED, token.getStatus());
        assertEquals(pharmacy.getId(), view.token().getFacilityId());
        assertEquals(TokenType.PHARMACY, view.token().getTokenType());
        assertEquals("P004", view.token().getTokenCode());
        assertEquals("MPI-000123", view.patientMpi());
        verify(events).save(argThat(event -> event.getEventType() == QueueTokenEventType.REGISTERED));
        verify(events).save(argThat(event -> event.getEventType() == QueueTokenEventType.TRANSFERRED_IN));
        // The clinic they registered at, then the pharmacy (which the clinic list skips).
        verify(clinics).recordVisit(eq(nomvula.getId()), eq(clinic.getId()), any());
        verify(clinics).recordVisit(eq(nomvula.getId()), eq(pharmacy.getId()), any());
    }

    @Test
    void aClinicThatDispensesItselfKeepsAPharmacyTokenInItsOwnPharmacyLine() {
        when(facilityService.dispensingFacilityFor(clinic.getId())).thenReturn(clinic);
        var view = service.createManualToken(registered(QueueService.ManualTokenKind.PHARMACY,
                "CHRONIC_CARE", VisitReason.FOLLOW_UP, null), UUID.randomUUID());

        assertEquals(clinic.getId(), view.token().getFacilityId());
        assertEquals(TokenType.PHARMACY, view.token().getTokenType());
        assertEquals(clinic.getId(), lastVisit.get().getFacilityId());
    }

    @Test
    void aRegisteredWalkInAtASelfDispensingClinicMovesToItsPharmacyLineOnTheSameVisit() {
        when(facilityService.dispensingFacilityFor(clinic.getId())).thenReturn(clinic);
        QueueToken token = withIdIfMissing(new QueueToken(null, clinic.getId(), TestStreams.CHRONIC_CARE,
                TokenType.STANDARD, 5, TokenPriority.NORMAL, true, Instant.parse("2026-11-11T07:00:00Z"),
                UUID.randomUUID()));
        when(tokens.findById(token.getId())).thenReturn(Optional.of(token));
        when(intakes.findById(token.getId())).thenReturn(Optional.of(QueueTokenIntake.forWalkIn(token.getId(),
                VisitReason.MEDICATION_COLLECTION, "Nomvula", "Dube", SA_ID, null, null, true)));

        var view = service.completeRegistration(token.getId(), nomvula.getId(), UUID.randomUUID());

        assertEquals(TokenStatus.CANCELLED, token.getStatus());
        assertEquals(clinic.getId(), view.token().getFacilityId());
        assertEquals(TokenType.PHARMACY, view.token().getTokenType());
        assertEquals(lastVisit.get().getId(), view.token().getVisitId());
        verify(clinics, never()).recordVisit(eq(nomvula.getId()), eq(pharmacy.getId()), any());
    }

    @Test
    void walkInsAndBadDetailsAreRefusedBeforeAnythingIsSaved() {
        assertThrows(InvalidManualTokenException.class,
                () -> service.createManualToken(walkIn(QueueService.ManualTokenKind.STANDARD, "8001015009088"),
                        UUID.randomUUID()));
        assertThrows(InvalidManualTokenException.class, () -> service.createManualToken(
                new QueueService.ManualTokenCommand(clinic.getId(), QueueService.ManualTokenKind.STANDARD, null,
                        "Thabo", " ", SA_ID, null, "GENERAL", VisitReason.NEW_PROBLEM, null),
                UUID.randomUUID()));
        assertThrows(InvalidManualTokenException.class, () -> service.createManualToken(
                registered(QueueService.ManualTokenKind.STANDARD, "GENERAL", VisitReason.FOLLOW_UP,
                        "12345"), UUID.randomUUID()));
        verify(tokens, never()).save(any());
    }

    @Test
    void smsGoesToTheNormalisedNumberAndNeverBlocksTheToken() {
        when(sms.send(eq("+27821234567"), anyString())).thenReturn(SmsGateway.Result.NOT_CONFIGURED);

        var view = service.createManualToken(registered(QueueService.ManualTokenKind.STANDARD,
                "GENERAL", VisitReason.FOLLOW_UP, "082 123 4567"), UUID.randomUUID());

        assertEquals("+27821234567", view.intake().getSmsMobileNumber());
        assertEquals(SmsStatus.NOT_CONFIGURED, view.intake().getSmsStatus());
        verify(sms).send(eq("+27821234567"), argThat(message -> message.contains("A004")
                && message.contains("Karen Park Clinic")));
    }

    @Test
    void anSmsServiceFailureIsRecordedAsFailed() {
        when(sms.send(anyString(), anyString())).thenThrow(new IllegalStateException("gateway down"));

        var view = service.createManualToken(registered(QueueService.ManualTokenKind.STANDARD,
                "GENERAL", VisitReason.FOLLOW_UP, "0821234567"), UUID.randomUUID());

        assertEquals(SmsStatus.FAILED, view.intake().getSmsStatus());
        assertEquals("A004", view.token().getTokenCode());
    }

    @Test
    void acceptedSmsIsRecordedOnTheGeneratedToken() {
        when(sms.send(anyString(), anyString())).thenReturn(SmsGateway.Result.SENT);
        var view = service.createManualToken(registered(QueueService.ManualTokenKind.STANDARD,
                "GENERAL", VisitReason.FOLLOW_UP, "0821234567"), UUID.randomUUID());
        assertEquals(SmsStatus.SENT, view.intake().getSmsStatus());
        verify(sms).send(eq("+27821234567"), eq("Welcome to Karen Park Clinic.\nYour queue token: A004\n11 Nov 2026, 09:30\nPlease keep your token and wait to be called. Thank you."));
        verify(visitSms, never()).schedule(any(), any(), any(), any());
        verify(intakes).save(view.intake());
    }

    @Test
    void mobileNumbersAreAcceptedAsReceptionTypesThem() {
        assertEquals("+27821234567", QueueService.normalizeMobileNumber("0821234567"));
        assertEquals("+27821234567", QueueService.normalizeMobileNumber("082-123-4567"));
        assertEquals("+27721234567", QueueService.normalizeMobileNumber("+27 72 123 4567"));
        assertEquals("+27621234567", QueueService.normalizeMobileNumber("27621234567"));
        assertNull(QueueService.normalizeMobileNumber("  "));
        assertThrows(InvalidManualTokenException.class, () -> QueueService.normalizeMobileNumber("0121234567"));
    }

    @Test
    void registeringAWalkInKeepsTheirTicketAndMovesThemIntoTheirStream() {
        QueueToken token = withIdIfMissing(new QueueToken(null, clinic.getId(), TestStreams.CHRONIC_CARE,
                TokenType.STANDARD, 9, TokenPriority.NORMAL, true, Instant.parse("2026-11-11T07:00:00Z"),
                UUID.randomUUID()));
        when(tokens.findById(token.getId())).thenReturn(Optional.of(token));
        when(intakes.findById(token.getId())).thenReturn(Optional.of(QueueTokenIntake.forWalkIn(token.getId(),
                VisitReason.MEDICATION_COLLECTION, "Nomvula", "Dube", SA_ID, LocalDate.of(1980, 1, 1),
                Gender.MALE, false)));

        var view = service.completeRegistration(token.getId(), nomvula.getId(), UUID.randomUUID());

        assertFalse(view.token().isAwaitingRegistration());
        assertEquals("C009", view.token().getTokenCode());
        assertEquals(QueueLane.stream("CHRONIC_CARE"), QueueLane.of(view.token()));
        assertEquals(nomvula.getId(), lastVisit.get().getPatientId());
        assertEquals("CHRONIC_CARE", lastVisit.get().getServiceStream());
        assertEquals(VisitType.FOLLOW_UP, lastVisit.get().getVisitType());
        assertEquals("MPI-000123", view.patientMpi());
        verify(events).save(argThat(event -> event.getEventType() == QueueTokenEventType.REGISTERED));
        verify(visitSms).schedule(eq(lastVisit.get()), eq(nomvula), eq(clinic), eq(view.token()));
    }

    @Test
    void aWalkInTokenIsOnlyLinkedToThePatientWithTheSameIdNumber() {
        QueueToken token = withIdIfMissing(new QueueToken(null, clinic.getId(), TestStreams.GENERAL,
                TokenType.STANDARD, 2, TokenPriority.NORMAL, true, Instant.parse("2026-11-11T07:00:00Z"),
                UUID.randomUUID()));
        when(tokens.findById(token.getId())).thenReturn(Optional.of(token));
        when(intakes.findById(token.getId())).thenReturn(Optional.of(QueueTokenIntake.forWalkIn(token.getId(),
                VisitReason.NEW_PROBLEM, "Someone", "Else", "9001015009086", null, null, false)));

        assertThrows(InvalidManualTokenException.class,
                () -> service.completeRegistration(token.getId(), nomvula.getId(), UUID.randomUUID()));
        assertTrue(token.isAwaitingRegistration());
        verify(visits, never()).save(any());
    }

    @Test
    void aRegisteredTokenCannotBeRegisteredAgain() {
        QueueToken token = withIdIfMissing(new QueueToken(UUID.randomUUID(), clinic.getId(), TestStreams.GENERAL,
                TokenType.STANDARD, 2, TokenPriority.NORMAL, true, Instant.parse("2026-11-11T07:00:00Z"),
                UUID.randomUUID()));
        when(tokens.findById(token.getId())).thenReturn(Optional.of(token));

        assertThrows(InvalidManualTokenException.class,
                () -> service.completeRegistration(token.getId(), nomvula.getId(), UUID.randomUUID()));
    }

    private static <T> T withId(T entity) {
        ReflectionTestUtils.setField(entity, "id", UUID.randomUUID());
        return entity;
    }

    private static <T> T withIdIfMissing(T entity) {
        if (ReflectionTestUtils.getField(entity, "id") == null) {
            ReflectionTestUtils.setField(entity, "id", UUID.randomUUID());
        }
        return entity;
    }
}
