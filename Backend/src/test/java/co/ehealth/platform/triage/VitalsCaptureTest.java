package co.ehealth.platform.triage;

import co.ehealth.platform.consultation.AllergyStatus;
import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.facility.Facility;
import co.ehealth.platform.facility.FacilityService;
import co.ehealth.platform.facility.FacilityType;
import co.ehealth.platform.identity.Gender;
import co.ehealth.platform.identity.PermissionService;
import co.ehealth.platform.identity.UserRepository;
import co.ehealth.platform.patient.Patient;
import co.ehealth.platform.patient.PatientService;
import co.ehealth.platform.visit.ConsultationRoom;
import co.ehealth.platform.visit.ConsultationRoomService;
import co.ehealth.platform.visit.InvalidVisitException;
import co.ehealth.platform.visit.Visit;
import co.ehealth.platform.visit.VisitRepository;
import co.ehealth.platform.visit.VisitType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

// Clinical Services -> Vitals (TriageService.recordVitals()).
class VitalsCaptureTest {
    final TriageAssessmentRepository repository = mock(TriageAssessmentRepository.class);
    final VisitRepository visits = mock(VisitRepository.class);
    final PatientService patients = mock(PatientService.class);
    final FacilityService facilities = mock(FacilityService.class);
    final ConsultationRoomService rooms = mock(ConsultationRoomService.class);
    final UUID patientId = UUID.randomUUID(), actor = UUID.randomUUID();
    final TriageService service = new TriageService(repository, visits, patients, mock(UserRepository.class),
            mock(AuditLogService.class), mock(PermissionService.class),
            Clock.fixed(Instant.parse("2026-09-08T12:00:00Z"), ZoneOffset.UTC), facilities, rooms);

    Visit visit;
    UUID visitId;
    Facility clinic;
    Patient patient;

    @BeforeEach void setup() {
        clinic = new Facility("Karen Park Clinic", "KPC", FacilityType.CLINIC);
        ReflectionTestUtils.setField(clinic, "id", UUID.randomUUID());
        visit = new Visit(patientId, clinic.getId(), VisitType.NEW, "GENERAL", Instant.parse("2026-09-08T11:00:00Z"), actor);
        visitId = UUID.randomUUID();
        ReflectionTestUtils.setField(visit, "id", visitId);
        patient = mock(Patient.class);
        when(visits.findById(visitId)).thenReturn(Optional.of(visit));
        when(patients.get(patientId)).thenReturn(patient);
        when(facilities.get(clinic.getId())).thenReturn(clinic);
        when(repository.save(any())).thenAnswer(invocation -> {
            TriageAssessment a = invocation.getArgument(0);
            if (a.getId() == null) ReflectionTestUtils.setField(a, "id", UUID.randomUUID());
            return a;
        });
    }

    private TriageService.VitalsCommand command(Double temp, Integer rr, Integer pulse, Integer sys, Integer dia,
                                                AdditionalObservations o, AllergyStatus allergyStatus, String allergies,
                                                UUID roomId, boolean confirm) {
        return new TriageService.VitalsCommand(visitId, temp, rr, pulse, sys, dia, o, "Looks well", allergyStatus,
                allergies, roomId, null, null, "test-key", confirm, null);
    }

    private TriageService.VitalsCommand retake(Double temp, RecaptureReason reason, UUID supersedes) {
        return new TriageService.VitalsCommand(visitId, temp, null, null, null, null, null, null,
                AllergyStatus.NONE_KNOWN, null, null, supersedes, null, "retake-key", false, reason);
    }

    // An earlier reading on this visit, taken at 10:05 Johannesburg time.
    private TriageAssessment earlierReading() {
        var earlier = TriageAssessment.phcVitals(visitId, 18, 80, 120, 80, 37.0, new AdditionalObservations(), null,
                AllergyStatus.NONE_KNOWN, null, false, null, actor, Instant.parse("2026-09-08T08:05:00Z"),
                Instant.parse("2026-09-08T08:05:00Z"), "first-key");
        ReflectionTestUtils.setField(earlier, "id", UUID.randomUUID());
        when(repository.findActiveOrderByObservedAtDesc(visitId)).thenReturn(List.of(earlier));
        return earlier;
    }

    @Test void recordsPhcVitalsWithoutTriageScoring() {
        var o = new AdditionalObservations();
        o.weightKg = 72.5; o.heightCm = 170.0; o.glucoseMmolL = 5.6; o.peakFlowLpm = 420.0;
        o.urineProtein = "ABNORMAL"; o.urinalysisNote = " cloudy ";
        var saved = service.recordVitals(command(37.0, 16, 72, 120, 80, o, AllergyStatus.KNOWN, " Penicillin ", null, false), actor);

        verify(repository).save(saved);
        assertEquals(VitalsForm.PHC_VITALS, saved.getForm());
        assertEquals(72, saved.getHeartRate());
        assertNull(saved.getTewsScore());
        assertNull(saved.getFinalColour());
        assertNull(saved.getScoringProfile());
        assertNull(saved.getOxygenSupport());
        assertEquals("cloudy", saved.getAdditionalObservations().urinalysisNote);
        assertEquals(AllergyStatus.KNOWN, saved.getAllergyStatus());
        assertEquals("Penicillin", saved.getAllergies());
        assertEquals("Looks well", saved.getVitalNotes());
        var response = TriageController.TriageAssessmentResponse.from(saved);
        assertEquals(VitalsForm.PHC_VITALS, response.form());
        assertEquals(25.1, response.additionalObservations().getBmi());
    }

    @Test void somethingMustBeMeasured() {
        var e = assertThrows(InvalidTriageCaptureException.class,
                () -> service.recordVitals(command(null, null, null, null, null, null, AllergyStatus.UNKNOWN, null, null, false), actor));
        assertTrue(e.getMessage().contains("at least one"));
        verify(repository, never()).save(any());
    }

    @Test void bloodPressureIsSystolicOverDiastolic() {
        assertThrows(InvalidTriageCaptureException.class,
                () -> service.recordVitals(command(null, null, null, 120, null, null, null, null, null, false), actor));
        var e = assertThrows(InvalidTriageCaptureException.class,
                () -> service.recordVitals(command(null, null, null, 80, 120, null, null, null, null, false), actor));
        assertTrue(e.getMessage().contains("systolic"));
    }

    @Test void knownAllergiesMustBeListedAndOthersAreNotKept() {
        assertThrows(InvalidTriageCaptureException.class,
                () -> service.recordVitals(command(37.0, null, null, null, null, null, AllergyStatus.KNOWN, " ", null, false), actor));
        var saved = service.recordVitals(command(37.0, null, null, null, null, null, AllergyStatus.NONE_KNOWN, "ignored", null, false), actor);
        assertNull(saved.getAllergies());
    }

    @Test void unusualValuesNeedConfirming() {
        var o = new AdditionalObservations(); o.weightKg = 5000.0;
        var error = assertThrows(InvalidTriageCaptureException.class,
                () -> service.recordVitals(command(39.0, null, 300, null, null, o, null, null, null, false), actor));
        assertTrue(error.getMessage().contains("Confirm"));
        assertTrue(error.getMessage().contains("Pulse rate 300"));
        verify(repository, never()).save(any());
        var saved = service.recordVitals(command(39.0, null, 300, null, null, o, null, null, null, true), actor);
        assertTrue(saved.isOutOfRangeConfirmed());
    }

    @Test void thePatientCanBeSentOnToAConsultationRoom() {
        ConsultationRoom room = new ConsultationRoom(clinic.getId(), "Room 2", null, 2, Instant.now());
        ReflectionTestUtils.setField(room, "id", UUID.randomUUID());
        when(rooms.requireForVisit(room.getId(), clinic)).thenReturn(room);

        service.recordVitals(command(36.8, null, null, null, null, null, null, null, room.getId(), false), actor);

        assertEquals(room.getId(), visit.getConsultationRoomId());
        verify(visits).save(visit);
    }

    @Test void aRoomAtAnotherClinicIsRefused() {
        UUID elsewhere = UUID.randomUUID();
        when(rooms.requireForVisit(elsewhere, clinic)).thenThrow(new InvalidVisitException("Room 9 isn't at Karen Park Clinic."));
        assertThrows(InvalidVisitException.class,
                () -> service.recordVitals(command(36.8, null, null, null, null, null, null, null, elsewhere, false), actor));
        verify(repository, never()).save(any());
    }

    @Test void theFirstReadingNeedsNoRecaptureReason() {
        var saved = service.recordVitals(retake(37.2, RecaptureReason.LONG_WAIT, null), actor);
        assertNull(saved.getRecaptureReason(), "nothing was retaken");
    }

    @Test void takingVitalsAgainSaysWhyAndKeepsTheEarlierReading() {
        var earlier = earlierReading();
        var e = assertThrows(InvalidTriageCaptureException.class,
                () -> service.recordVitals(retake(38.4, null, null), actor));
        assertEquals("Vitals were already taken for this visit at 10:05. Choose why you're taking them again.", e.getMessage());
        verify(repository, never()).save(any());

        var again = service.recordVitals(retake(38.4, RecaptureReason.LONG_WAIT, null), actor);
        assertEquals(RecaptureReason.LONG_WAIT, again.getRecaptureReason());
        assertEquals(38.4, again.getTemperatureCelsius());
        assertNull(again.getSupersedesAssessmentId());
        assertEquals(TriageAssessmentStatus.ACTIVE, earlier.getStatus(), "the earlier reading stays");
        assertEquals(RecaptureReason.LONG_WAIT, TriageController.TriageAssessmentResponse.from(again).recaptureReason());
    }

    @Test void aCorrectionReplacesTheReadingWithoutARecaptureReason() {
        var earlier = earlierReading();
        when(repository.findById(earlier.getId())).thenReturn(Optional.of(earlier));
        var corrected = service.recordVitals(retake(37.4, null, earlier.getId()), actor);
        assertEquals(earlier.getId(), corrected.getSupersedesAssessmentId());
        assertNull(corrected.getRecaptureReason());
        assertEquals(TriageAssessmentStatus.SUPERSEDED, earlier.getStatus());
    }

    @Test void onlyAFemalePatientHasAPregnancyTest() {
        var o = new AdditionalObservations(); o.pregnancyTest = "NOT_TESTED";
        when(patient.getGender()).thenReturn(Gender.MALE);
        var e = assertThrows(InvalidTriageCaptureException.class,
                () -> service.recordVitals(command(36.8, null, null, null, null, o, null, null, null, false), actor));
        assertEquals("A pregnancy test is only recorded for female patients.", e.getMessage());
        verify(repository, never()).save(any());

        when(patient.getGender()).thenReturn(Gender.FEMALE);
        var saved = service.recordVitals(command(36.8, null, null, null, null, o, null, null, null, false), actor);
        assertEquals("NOT_TESTED", saved.getAdditionalObservations().pregnancyTest);
    }

    @Test void retryReturnsOriginalWithoutSavingAnotherReading() {
        var saved = mock(TriageAssessment.class);
        when(repository.findByVisitIdAndIdempotencyKey(visitId, "test-key")).thenReturn(Optional.of(saved));
        assertSame(saved, service.recordVitals(command(37.0, null, null, null, null, null, null, null, null, false), actor));
        verify(repository, never()).save(any());
    }
}
