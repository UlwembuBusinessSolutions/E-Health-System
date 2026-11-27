package co.ehealth.platform.visit;

import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.core.notification.SmsGateway;
import co.ehealth.platform.facility.Facility;
import co.ehealth.platform.facility.FacilityRepository;
import co.ehealth.platform.facility.FacilityService;
import co.ehealth.platform.facility.FacilityType;
import co.ehealth.platform.identity.Gender;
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
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

// Patient Registration -> Add New Visit (VisitService.addVisit()).
class AddNewVisitTest {

    private static final String SA_ID = "8001015009087";
    private static final Instant NOW = Instant.parse("2026-11-17T07:30:00Z");

    private final QueueTokenRepository tokens = mock(QueueTokenRepository.class);
    private final QueueTokenIntakeRepository intakes = mock(QueueTokenIntakeRepository.class);
    private final VisitRepository visits = mock(VisitRepository.class);
    private final PatientService patients = mock(PatientService.class);
    private final FacilityRepository facilities = mock(FacilityRepository.class);
    private final FacilityService facilityService = mock(FacilityService.class);
    private final PatientClinicService clinics = mock(PatientClinicService.class);
    private final ServiceStreamService streams = TestStreams.service();
    private final ConsultationRoomService rooms = mock(ConsultationRoomService.class);
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    private final PermissionService permissions = mock(PermissionService.class);
    private final AtomicReference<Visit> lastVisit = new AtomicReference<>();
    private final QueueTokenEventRepository events = mock(QueueTokenEventRepository.class);
    private final java.util.Map<UUID, QueueToken> savedTokens = new java.util.HashMap<>();
    private final VisitSmsService visitSms = mock(VisitSmsService.class);

    private final QueueService queue = new QueueService(tokens, events, intakes, visits,
            patients, mock(AuditLogService.class), clock, permissions, facilities, facilityService,
            mock(SmsGateway.class), clinics, streams, visitSms);
    private final VisitService service = new VisitService(visits, patients, facilityService, facilities, queue,
            mock(AuditLogService.class), clock, permissions, clinics, streams, tokens, rooms, visitSms);

    private Facility clinic;
    private Patient nomvula;

    @BeforeEach
    void setUp() {
        clinic = withId(new Facility("Karen Park Clinic", "KPC", FacilityType.CLINIC));
        when(facilities.findById(clinic.getId())).thenReturn(Optional.of(clinic));
        when(facilities.findAllById(any())).thenReturn(List.of(clinic));
        when(facilityService.get(clinic.getId())).thenReturn(clinic);

        nomvula = withId(new Patient("MPI-000123", "Nomvula", "Dube", LocalDate.of(1980, 1, 1), Gender.FEMALE,
                CitizenshipStatus.SA_CITIZEN, SA_ID, "1 Main Road", "0821234567", null, null, null, null, null,
                null, Instant.parse("2026-01-01T00:00:00Z")));
        when(patients.get(nomvula.getId())).thenReturn(nomvula);

        when(tokens.countByFacilityIdAndTokenPrefixAndIssuedAtBetween(any(), anyString(), any(), any())).thenReturn(3L);
        when(tokens.save(any())).thenAnswer(inv -> {
            QueueToken token = withIdIfMissing(inv.getArgument(0));
            savedTokens.put(token.getId(), token);
            return token;
        });
        when(tokens.findPatientOpenTokens(any(), any(), any(), anyList())).thenReturn(List.of());
        when(visits.save(any())).thenAnswer(inv -> {
            Visit visit = withIdIfMissing(inv.getArgument(0));
            lastVisit.set(visit);
            return visit;
        });
        when(visits.findById(any())).thenAnswer(inv -> Optional.ofNullable(lastVisit.get()));
        when(visits.findByPatientIdOrderByVisitDateTimeDesc(any())).thenReturn(List.of());
        when(visits.nextVisitSequence(any())).thenReturn(3);
    }

    private VisitService.AddVisitCommand command(String stream, VisitType type, UUID walkInToken) {
        return new VisitService.AddVisitCommand(nomvula.getId(), clinic.getId(), stream, null, type,
                ReferralSource.SELF, FirstStop.VITALS, null, walkInToken);
    }

    // A ticket the desk issued today for Nomvula as a registered patient: the
    // desk opened its visit (stream and reason only, no allocation yet).
    private QueueToken deskTicket(ServiceStream stream, Visit.Details details) {
        return deskTicket(stream, details, NOW.minusSeconds(1200));
    }

    private QueueToken deskTicket(ServiceStream stream, Visit.Details details, Instant issuedAt) {
        Visit deskVisit = withIdIfMissing(new Visit(nomvula.getId(), clinic.getId(), VisitType.NEW, stream.getCode(),
                issuedAt, UUID.randomUUID(), null, details));
        deskVisit.assignNumber(Visit.number(issuedAt.atZone(java.time.ZoneId.of(clinic.getTimezone())).toLocalDate(), 1));
        when(visits.findById(deskVisit.getId())).thenReturn(Optional.of(deskVisit));
        QueueToken ticket = withIdIfMissing(new QueueToken(deskVisit.getId(), clinic.getId(), stream, TokenType.STANDARD,
                2, TokenPriority.NORMAL, true, issuedAt, UUID.randomUUID()));
        when(tokens.findById(ticket.getId())).thenReturn(Optional.of(ticket));
        when(tokens.findPatientOpenTokens(eq(nomvula.getId()), eq(clinic.getId()), any(), anyList()))
                .thenReturn(List.of(ticket));
        return ticket;
    }

    @Test
    void anOvernightDeskTicketKeepsItsVisitNumberAndQueuePosition() {
        Instant lastNight = Instant.parse("2026-11-16T21:50:00Z"); // 23:50 in South Africa
        QueueToken ticket = deskTicket(TestStreams.GENERAL, Visit.Details.none(), lastNight);

        var context = service.newVisitContext(nomvula.getId(), clinic.getId());
        assertEquals(ticket, context.tokenHeldToday());
        var added = service.addVisit(command("GENERAL", VisitType.NEW, null), UUID.randomUUID());

        assertTrue(added.onDeskTicket());
        assertEquals(ticket.getId(), added.token().getId());
        assertEquals(lastNight, added.token().getIssuedAt());
        assertEquals(lastNight, added.visit().getVisitDateTime());
        assertEquals("VST261116-01", added.visit().getVisitNumber());
        verify(visits, never()).nextVisitSequence(any());
    }

    @Test
    void anAlreadyRecordedOvernightVisitCannotBeDuplicated() {
        deskTicket(TestStreams.GENERAL, new Visit.Details(null, ReferralSource.SELF, FirstStop.VITALS,
                PatientCategory.AGE_20_AND_OLDER, null), Instant.parse("2026-11-16T21:50:00Z"));

        assertTrue(service.newVisitContext(nomvula.getId(), clinic.getId()).visitHeldToday().hasAllocation());
        var error = assertThrows(InvalidVisitException.class,
                () -> service.addVisit(command("GENERAL", VisitType.NEW, null), UUID.randomUUID()));
        assertTrue(error.getMessage().contains("Visit VST261116-01 is already open"));
        verify(visits, never()).save(any());
        verify(visitSms, never()).schedule(any(), any(), any(), any());
    }

    @Test
    void anOvernightWalkInKeepsTheOriginalTicketWhenRegisteredInTheMorning() {
        Instant lastNight = Instant.parse("2026-11-16T21:50:00Z");
        QueueToken walkIn = withIdIfMissing(new QueueToken(null, clinic.getId(), TestStreams.GENERAL,
                TokenType.STANDARD, 7, TokenPriority.NORMAL, true, lastNight, UUID.randomUUID()));
        when(tokens.findById(walkIn.getId())).thenReturn(Optional.of(walkIn));
        when(intakes.findById(walkIn.getId())).thenReturn(Optional.of(QueueTokenIntake.forWalkIn(walkIn.getId(),
                VisitReason.NEW_PROBLEM, "Nomvula", "Dube", null, null, null, false)));

        var added = service.addVisit(command("GENERAL", VisitType.NEW, walkIn.getId()), UUID.randomUUID());

        assertEquals(walkIn.getId(), added.token().getId());
        assertEquals(lastNight, added.token().getIssuedAt());
        assertEquals("A007", added.token().getTokenCode());
        assertEquals(added.visit().getId(), walkIn.getVisitId());
    }

    @Test
    void opensTheVisitAndIssuesATicketWithTheStreamsLetter() {
        VisitService.AddedVisit added = service.addVisit(command("CHRONIC_CARE", VisitType.FOLLOW_UP, null),
                UUID.randomUUID());

        assertEquals("C004", added.token().getTokenCode());
        // The third visit in the organisation today.
        assertEquals("VST261117-03", added.visit().getVisitNumber());
        assertFalse(added.onDeskTicket());
        assertEquals(TokenPriority.NORMAL, added.token().getPriority());
        assertEquals(added.visit().getId(), added.token().getVisitId());
        Visit visit = added.visit();
        assertEquals("CHRONIC_CARE", visit.getServiceStream());
        assertEquals(VisitType.FOLLOW_UP, visit.getVisitType());
        assertEquals(ReferralSource.SELF, visit.getReferredBy());
        assertEquals(FirstStop.VITALS, visit.getFirstStop());
        // Born 1980: counted as 20 years and older.
        assertEquals(PatientCategory.AGE_20_AND_OLDER, visit.getPatientCategory());
        verify(clinics).recordVisit(eq(nomvula.getId()), eq(clinic.getId()), any());
        verify(visitSms).schedule(eq(added.visit()), eq(nomvula), eq(clinic), eq(added.token()));
    }

    @Test
    void anEmergencyGoesToTheFrontOfItsStream() {
        VisitService.AddedVisit added = service.addVisit(command("GENERAL", VisitType.EMERGENCY, null),
                UUID.randomUUID());

        assertEquals("A004", added.token().getTokenCode());
        assertEquals(TokenPriority.EMERGENCY, added.token().getPriority());
    }

    @Test
    void aPatientCanVisitAsOftenAsTheyNeedEachVisitWithItsOwnNumber() {
        Visit earlierToday = withIdIfMissing(new Visit(nomvula.getId(), clinic.getId(), VisitType.NEW, "GENERAL",
                NOW.minusSeconds(3600), UUID.randomUUID()));
        when(visits.findByPatientIdOrderByVisitDateTimeDesc(nomvula.getId())).thenReturn(List.of(earlierToday));

        VisitService.AddedVisit added = service.addVisit(command("GENERAL", VisitType.FOLLOW_UP, null),
                UUID.randomUUID());

        assertEquals("A004", added.token().getTokenCode());
        assertEquals("VST261117-03", added.visit().getVisitNumber());
    }

    @Test
    void aTicketFromTheDeskGetsItsVisitRecordedOnIt() {
        QueueToken ticket = deskTicket(TestStreams.CHRONIC_CARE, Visit.Details.category(PatientCategory.AGE_20_AND_OLDER));

        VisitService.AddedVisit added = service.addVisit(command("CHRONIC_CARE", VisitType.FOLLOW_UP, null),
                UUID.randomUUID());

        assertTrue(added.onDeskTicket());
        assertEquals(ticket.getId(), added.token().getId());
        assertEquals("C002", added.token().getTokenCode());
        Visit visit = added.visit();
        assertEquals(ticket.getVisitId(), visit.getId());
        assertEquals("VST261117-01", visit.getVisitNumber());
        assertEquals(VisitType.FOLLOW_UP, visit.getVisitType());
        assertEquals(FirstStop.VITALS, visit.getFirstStop());
        assertEquals(ReferralSource.SELF, visit.getReferredBy());
        verify(tokens, never()).countByFacilityIdAndTokenPrefixAndIssuedAtBetween(any(), anyString(), any(), any());
    }

    @Test
    void anEmergencyRecordedOnADeskTicketMovesItToTheFront() {
        deskTicket(TestStreams.GENERAL, Visit.Details.none());

        VisitService.AddedVisit added = service.addVisit(command("GENERAL", VisitType.EMERGENCY, null),
                UUID.randomUUID());

        assertEquals("A002", added.token().getTokenCode());
        assertEquals(TokenPriority.EMERGENCY, added.token().getPriority());
    }

    @Test
    void anotherStreamThanTheDeskTicketsGivesThePatientATicketInThatStream() {
        QueueToken ticket = deskTicket(TestStreams.MATERNAL_CHILD, Visit.Details.none());

        VisitService.AddedVisit added = service.addVisit(command("GENERAL", VisitType.NEW, null), UUID.randomUUID());

        // Same visit, now in the acute stream, on a new A ticket.
        assertTrue(added.onDeskTicket());
        assertEquals("VST261117-01", added.visit().getVisitNumber());
        assertEquals("GENERAL", added.visit().getServiceStream());
        assertEquals("A004", added.token().getTokenCode());
        assertEquals("GENERAL", added.token().getServiceStream());
        assertEquals(added.visit().getId(), added.token().getVisitId());
        assertEquals("M002", added.replacedTokenCode());
        // The M ticket is handed back.
        assertEquals(TokenStatus.CANCELLED, ticket.getStatus());
        assertEquals("Moved to Acute Episodic Care: new ticket A004", ticket.getCancelReason());
        verify(events).save(org.mockito.ArgumentMatchers.argThat(e -> e.getTokenId().equals(ticket.getId())
                && e.getEventType() == QueueTokenEventType.STREAM_CHANGED));
    }

    @Test
    void anEmergencyInAnotherStreamGoesToTheFrontOfThatStream() {
        deskTicket(TestStreams.MATERNAL_CHILD, Visit.Details.none());
        when(tokens.findById(any())).thenAnswer(inv -> Optional.ofNullable(savedTokens.get(inv.getArgument(0))));

        VisitService.AddedVisit added = service.addVisit(command("GENERAL", VisitType.EMERGENCY, null),
                UUID.randomUUID());

        assertEquals("A004", added.token().getTokenCode());
        assertEquals(TokenPriority.EMERGENCY, added.token().getPriority());
    }

    @Test
    void theDeskTicketIsKeptInItsOwnStream() {
        QueueToken ticket = deskTicket(TestStreams.MATERNAL_CHILD, Visit.Details.none());

        VisitService.AddedVisit added = service.addVisit(command("MATERNAL_CHILD", VisitType.NEW, null),
                UUID.randomUUID());

        assertEquals(ticket.getId(), added.token().getId());
        assertNull(added.replacedTokenCode());
        assertEquals(TokenStatus.ISSUED, ticket.getStatus());
    }

    @Test
    void theSameVisitIsntRecordedTwice() {
        deskTicket(TestStreams.GENERAL, new Visit.Details(null, ReferralSource.SELF, FirstStop.VITALS,
                PatientCategory.AGE_20_AND_OLDER, null));

        var e = assertThrows(InvalidVisitException.class,
                () -> service.addVisit(command("GENERAL", VisitType.NEW, null), UUID.randomUUID()));
        assertTrue(e.getMessage().contains("Visit VST261117-01 is already open"), e.getMessage());
        assertTrue(e.getMessage().contains("ticket A002"), e.getMessage());
    }

    @Test
    void theContextCountsVisitsOncePerJourney() {
        Visit sixDaysAgo = withIdIfMissing(new Visit(nomvula.getId(), clinic.getId(), VisitType.NEW, "GENERAL",
                NOW.minusSeconds(6 * 86_400), UUID.randomUUID()));
        Visit twoDaysAgo = withIdIfMissing(new Visit(nomvula.getId(), clinic.getId(), VisitType.NEW, "GENERAL",
                NOW.minusSeconds(2 * 86_400), UUID.randomUUID()));
        // The second leg of a transfer isn't another visit.
        Visit transferLeg = withIdIfMissing(new Visit(nomvula.getId(), clinic.getId(), VisitType.NEW, "GENERAL",
                NOW.minusSeconds(2 * 86_400 - 60), UUID.randomUUID(), twoDaysAgo.getId(), Visit.Details.none()));
        when(visits.findByPatientIdOrderByVisitDateTimeDesc(nomvula.getId()))
                .thenReturn(List.of(transferLeg, twoDaysAgo, sixDaysAgo));

        VisitService.NewVisitContext context = service.newVisitContext(nomvula.getId(), clinic.getId());

        assertEquals(2, context.totalVisits());
        assertEquals(twoDaysAgo, context.lastVisit());
        assertEquals("Karen Park Clinic", context.lastVisitFacilityName());
        assertNull(context.tokenHeldToday());
        assertEquals(PatientCategory.AGE_20_AND_OLDER, context.patientCategory());
    }

    @Test
    void straightToConsultationGivesThePatientARoom() {
        ConsultationRoom room3 = withIdIfMissing(new ConsultationRoom(clinic.getId(), "Room 3", null, 3, NOW));
        when(rooms.requireForVisit(room3.getId(), clinic)).thenReturn(room3);

        VisitService.AddedVisit added = service.addVisit(new VisitService.AddVisitCommand(nomvula.getId(),
                clinic.getId(), "GENERAL", null, VisitType.NEW, null, FirstStop.CONSULTATION, room3.getId(), null),
                UUID.randomUUID());

        assertEquals(room3.getId(), added.visit().getConsultationRoomId());
        assertEquals("Room 3", added.room().getName());
    }

    @Test
    void theVitalsRoomNeedsNoConsultationRoom() {
        VisitService.AddedVisit added = service.addVisit(command("GENERAL", VisitType.NEW, null), UUID.randomUUID());

        assertNull(added.visit().getConsultationRoomId());
        verify(rooms, never()).requireForVisit(any(), any());
    }

    @Test
    void aWalkInKeepsTheTicketTheyAreAlreadyHolding() {
        QueueToken walkIn = withIdIfMissing(new QueueToken(null, clinic.getId(), TestStreams.GENERAL,
                TokenType.STANDARD, 7, TokenPriority.NORMAL, true, NOW.minusSeconds(900), UUID.randomUUID()));
        when(tokens.findById(walkIn.getId())).thenReturn(Optional.of(walkIn));
        when(intakes.findById(walkIn.getId())).thenReturn(Optional.of(QueueTokenIntake.forWalkIn(walkIn.getId(),
                VisitReason.NEW_PROBLEM, "Nomvula", "Dube", SA_ID, null, null, false)));

        VisitService.AddedVisit added = service.addVisit(command("GENERAL", VisitType.NEW, walkIn.getId()),
                UUID.randomUUID());

        assertEquals("A007", added.token().getTokenCode());
        assertEquals(added.visit().getId(), walkIn.getVisitId());
        assertFalse(walkIn.isAwaitingRegistration());
    }

    @Test
    void aWalkInPutInAnotherStreamIsGivenATicketInThatStream() {
        QueueToken walkIn = withIdIfMissing(new QueueToken(null, clinic.getId(), TestStreams.MATERNAL_CHILD,
                TokenType.STANDARD, 7, TokenPriority.PRIORITY, true, NOW.minusSeconds(900), UUID.randomUUID()));
        when(tokens.findById(walkIn.getId())).thenReturn(Optional.of(walkIn));
        when(intakes.findById(walkIn.getId())).thenReturn(Optional.of(QueueTokenIntake.forWalkIn(walkIn.getId(),
                VisitReason.NEW_PROBLEM, "Nomvula", "Dube", null, null, null, false)));

        VisitService.AddedVisit added = service.addVisit(command("GENERAL", VisitType.NEW, walkIn.getId()),
                UUID.randomUUID());

        // Registered on their M ticket, then moved: a new A ticket, same priority.
        assertEquals(added.visit().getId(), walkIn.getVisitId());
        assertEquals(TokenStatus.CANCELLED, walkIn.getStatus());
        assertEquals("A004", added.token().getTokenCode());
        assertEquals(TokenPriority.PRIORITY, added.token().getPriority());
        assertEquals(added.visit().getId(), added.token().getVisitId());
        assertEquals("M007", added.replacedTokenCode());
    }

    @Test
    void visitsAreOpenedAtAClinicNotAPharmacy() {
        Facility pharmacy = withId(new Facility("Karen Park Pharmacy", "KPP", FacilityType.PHARMACY));
        when(facilityService.get(pharmacy.getId())).thenReturn(pharmacy);

        assertThrows(InvalidVisitException.class, () -> service.addVisit(new VisitService.AddVisitCommand(
                nomvula.getId(), pharmacy.getId(), "GENERAL", null, VisitType.NEW, null, FirstStop.VITALS, null, null),
                UUID.randomUUID()));
    }

    private static <T> T withId(T entity) {
        ReflectionTestUtils.setField(entity, "id", UUID.randomUUID());
        return entity;
    }

    @Test
    void startingAVisitFromThePatientRecordAlsoSendsTheVisitNumber() {
        var started = service.createVisit(new VisitService.CreateVisitCommand(nomvula.getId(), clinic.getId(),
                VisitType.NEW, "GENERAL"), UUID.randomUUID());
        verify(visitSms).schedule(eq(started.visit()), eq(nomvula), eq(clinic), eq(started.token()));
    }

    private static <T> T withIdIfMissing(T entity) {
        if (ReflectionTestUtils.getField(entity, "id") == null) {
            ReflectionTestUtils.setField(entity, "id", UUID.randomUUID());
        }
        return entity;
    }
}
