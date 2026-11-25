package co.ehealth.platform.patientcare;

import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.facility.Facility;
import co.ehealth.platform.facility.FacilityRepository;
import co.ehealth.platform.facility.FacilityType;
import co.ehealth.platform.identity.Gender;
import co.ehealth.platform.identity.PermissionService;
import co.ehealth.platform.identity.UserRepository;
import co.ehealth.platform.patient.Patient;
import co.ehealth.platform.patient.PatientService;
import co.ehealth.platform.patientcare.ConsentForm.Acknowledgement;
import co.ehealth.platform.patientcare.ConsentForm.Decision;
import co.ehealth.platform.patientcare.ConsentForm.Signer;
import co.ehealth.platform.patientcare.ConsentSignatureStorage.Party;
import co.ehealth.platform.visit.Visit;
import co.ehealth.platform.visit.VisitRepository;
import co.ehealth.platform.visit.VisitType;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ConsentServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-18T09:00:00Z");
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3};

    private final ConsentFormRepository forms = mock(ConsentFormRepository.class);
    private final ConsentSignatureStorage storage = mock(ConsentSignatureStorage.class);
    private final VisitRepository visits = mock(VisitRepository.class);
    private final PatientService patients = mock(PatientService.class);
    private final UserRepository users = mock(UserRepository.class);
    private final FacilityRepository facilities = mock(FacilityRepository.class);
    private final ConsentService service = new ConsentService(forms, storage, visits, patients, users, facilities,
            mock(AuditLogService.class), mock(PermissionService.class), Clock.fixed(NOW, ZoneOffset.UTC));

    private Visit visit;
    private Patient patient;

    @BeforeEach
    void setUp() {
        patient = mock(Patient.class);
        when(patient.getId()).thenReturn(UUID.randomUUID());
        when(patient.getDateOfBirth()).thenReturn(LocalDate.of(1990, 5, 1));
        when(patient.getGender()).thenReturn(Gender.FEMALE);
        when(patient.getFirstName()).thenReturn("Shaka");
        when(patient.getLastName()).thenReturn("Khoza");
        Facility clinic = new Facility("Karen Park Clinic", "KPC", FacilityType.CLINIC);
        ReflectionTestUtils.setField(clinic, "id", UUID.randomUUID());
        when(facilities.findById(clinic.getId())).thenReturn(Optional.of(clinic));
        visit = new Visit(patient.getId(), clinic.getId(), VisitType.NEW, "GENERAL", NOW, UUID.randomUUID());
        ReflectionTestUtils.setField(visit, "id", UUID.randomUUID());
        when(visits.findById(visit.getId())).thenReturn(Optional.of(visit));
        when(patients.get(patient.getId())).thenReturn(patient);
        when(forms.save(any())).thenAnswer(inv -> {
            ConsentForm f = inv.getArgument(0);
            ReflectionTestUtils.setField(f, "id", UUID.randomUUID());
            return f;
        });
        when(users.findAllById(any())).thenReturn(List.of());
        when(visits.findAllById(any())).thenReturn(List.of(visit));
    }

    private ConsentService.SignCommand command(Decision decision, Signer signer, String guardian, byte[] client,
                                               byte[] worker, List<Acknowledgement> acks) {
        return new ConsentService.SignCommand(visit.getId(), decision, "  Pap smear  ", signer, guardian, acks, client, worker);
    }

    @Test
    void aSignedConsentIsSavedWithBothSignatures() {
        var signed = service.sign(command(Decision.CONSENT, Signer.PATIENT, null, PNG, PNG,
                List.of(Acknowledgement.QUESTIONS_ANSWERED)), UUID.randomUUID());

        ConsentForm form = signed.form();
        assertEquals("Pap smear", form.getProcedureDescription());
        // The wording as signed, with the blanks filled in.
        assertEquals("I, Shaka Khoza, give permission to undergo the following procedure: Pap smear, to be done at "
                + "Karen Park Clinic on 18/11/2026.", form.getStatement());
        assertEquals(patient.getId(), form.getPatientId());
        // Acknowledgements belong to a refusal only.
        assertEquals(List.of(), form.getAcknowledgements());
        verify(storage).store(eq(form.getId()), eq(Party.CLIENT), eq(PNG));
        verify(storage).store(eq(form.getId()), eq(Party.HEALTH_WORKER), eq(PNG));
    }

    @Test
    void aRefusalKeepsWhatWasAcknowledged() {
        var signed = service.sign(command(Decision.REFUSAL, Signer.PATIENT, null, PNG, PNG,
                List.of(Acknowledgement.UNDERSTANDS_RISK_OF_REFUSING, Acknowledgement.CONDITION_EXPLAINED,
                        Acknowledgement.CONDITION_EXPLAINED)), UUID.randomUUID());

        assertEquals(List.of(Acknowledgement.CONDITION_EXPLAINED, Acknowledgement.UNDERSTANDS_RISK_OF_REFUSING),
                signed.form().getAcknowledgements());
        assertEquals("I, Shaka Khoza, refuse to undergo the following test, treatment or procedure: Pap smear, at "
                + "Karen Park Clinic on 18/11/2026.", signed.form().getStatement());
    }

    @Test
    void bothPartiesMustSign() {
        var noClient = assertThrows(InvalidPatientCareException.class, () -> service.sign(
                command(Decision.CONSENT, Signer.PATIENT, null, null, PNG, null), UUID.randomUUID()));
        assertEquals("The patient must sign.", noClient.getMessage());
        var notAnImage = assertThrows(InvalidPatientCareException.class, () -> service.sign(
                command(Decision.CONSENT, Signer.PATIENT, null, PNG, new byte[]{1, 2, 3, 4, 5, 6, 7, 8, 9}, null),
                UUID.randomUUID()));
        assertEquals("The health worker must sign.", notAnImage.getMessage());
        verify(forms, never()).save(any());
    }

    @Test
    void aGuardianSignsForAChildAndMustBeNamed() {
        when(patient.getDateOfBirth()).thenReturn(LocalDate.of(2018, 1, 1));

        var child = assertThrows(InvalidPatientCareException.class, () -> service.sign(
                command(Decision.CONSENT, Signer.PATIENT, null, PNG, PNG, null), UUID.randomUUID()));
        assertEquals("A parent or guardian signs for a patient under 12.", child.getMessage());
        var unnamed = assertThrows(InvalidPatientCareException.class, () -> service.sign(
                command(Decision.CONSENT, Signer.GUARDIAN, " ", PNG, PNG, null), UUID.randomUUID()));
        assertEquals("Enter the parent or guardian's name.", unnamed.getMessage());

        var signed = service.sign(command(Decision.CONSENT, Signer.GUARDIAN, " Thandi Dube ", PNG, PNG, null),
                UUID.randomUUID());
        assertEquals("Thandi Dube", signed.form().getGuardianName());
        assertEquals("I, Thandi Dube, parent/guardian, give permission for Shaka Khoza to undergo the following "
                + "procedure/test: Pap smear, to be done at Karen Park Clinic on 18/11/2026.", signed.form().getStatement());
    }
}
