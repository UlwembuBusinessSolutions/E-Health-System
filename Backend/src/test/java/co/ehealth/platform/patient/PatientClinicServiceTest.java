package co.ehealth.platform.patient;

import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.facility.Facility;
import co.ehealth.platform.facility.FacilityRepository;
import co.ehealth.platform.facility.FacilityType;
import co.ehealth.platform.identity.Gender;
import co.ehealth.platform.identity.PermissionService;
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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

// The clinics a patient attends (V67) and "Is the patient from another clinic?".
class PatientClinicServiceTest {

    private final PatientClinicRepository clinics = mock(PatientClinicRepository.class);
    private final PatientRepository patients = mock(PatientRepository.class);
    private final FacilityRepository facilities = mock(FacilityRepository.class);
    private final PatientClinicService service = new PatientClinicService(clinics, patients, facilities,
            mock(PermissionService.class), mock(AuditLogService.class),
            Clock.fixed(Instant.parse("2026-11-12T08:00:00Z"), ZoneOffset.UTC));

    private Facility karenPark;
    private Facility laudium;
    private Patient patient;
    private Patient other;

    @BeforeEach
    void setUp() {
        karenPark = facility("Karen Park Clinic", FacilityType.CLINIC);
        laudium = facility("Laudium Clinic", FacilityType.CLINIC);
        when(facilities.findAll()).thenReturn(List.of(karenPark, laudium));
        patient = patient("DC-0000001", "Nomvula", "Dube");
        other = patient("DC-0000002", "Thabo", "Mokoena");
        when(clinics.save(any())).thenAnswer(inv -> inv.getArgument(0));
    }

    private Facility facility(String name, FacilityType type) {
        Facility f = new Facility(name, name.substring(0, 3).toUpperCase(), type);
        ReflectionTestUtils.setField(f, "id", UUID.randomUUID());
        when(facilities.findById(f.getId())).thenReturn(Optional.of(f));
        return f;
    }

    private Patient patient(String mpi, String first, String last) {
        Patient p = new Patient(mpi, first, last, LocalDate.of(1980, 1, 1), Gender.FEMALE, CitizenshipStatus.SA_CITIZEN,
                null, "1 Main Road", "0821234567", null, null, null, null, null, null, Instant.now());
        ReflectionTestUtils.setField(p, "id", UUID.randomUUID());
        when(patients.findById(p.getId())).thenReturn(Optional.of(p));
        return p;
    }

    @Test
    void registeringMakesTheClinicTheirFirstWithItsFileNumber() {
        service.registerAt(patient.getId(), karenPark.getId(), " kp/10234 ", null);

        verify(clinics).save(org.mockito.ArgumentMatchers.argThat(c -> c.getFacilityId().equals(karenPark.getId())
                && "KP/10234".equals(c.getFileNumber()) && c.getHowJoined() == ClinicJoinedHow.REGISTERED_HERE));
    }

    @Test
    void aFileNumberAlreadyUsedAtTheClinicIsRefusedNamingWhoHasIt() {
        when(clinics.findByFacilityIdAndFileNumber(karenPark.getId(), "10234")).thenReturn(Optional.of(
                new PatientClinic(other.getId(), karenPark.getId(), "10234", ClinicJoinedHow.REGISTERED_HERE,
                        Instant.now(), null)));

        var error = assertThrows(InvalidPatientDetailsException.class,
                () -> service.registerAt(patient.getId(), karenPark.getId(), "10234", null));

        assertTrue(error.getMessage().contains("Thabo Mokoena"));
        verify(clinics, never()).save(any());
        assertThrows(InvalidPatientDetailsException.class,
                () -> service.registerAt(patient.getId(), null, "10234", null));
        assertThrows(InvalidPatientDetailsException.class,
                () -> service.registerAt(patient.getId(), karenPark.getId(), "not a number!", null));
    }

    @Test
    void aPatientFromAnotherClinicIsAddedHereWithTheSameRecord() {
        var joined = service.join(patient.getId(), laudium.getId(), "ld-555", UUID.randomUUID());

        assertEquals(laudium.getId(), joined.facilityId());
        assertEquals("Laudium Clinic", joined.facilityName());
        assertEquals("LD-555", joined.fileNumber());
        assertEquals(ClinicJoinedHow.FROM_ANOTHER_CLINIC, joined.howJoined());
    }

    @Test
    void joiningWithoutAFileNumberThenGivingOneLater() {
        var joined = service.join(patient.getId(), laudium.getId(), "  ", UUID.randomUUID());
        assertNull(joined.fileNumber());

        PatientClinic row = new PatientClinic(patient.getId(), laudium.getId(), null,
                ClinicJoinedHow.FROM_ANOTHER_CLINIC, Instant.now(), null);
        when(clinics.findByPatientIdAndFacilityId(patient.getId(), laudium.getId())).thenReturn(Optional.of(row));
        assertEquals("LD-1", service.join(patient.getId(), laudium.getId(), "ld-1", UUID.randomUUID()).fileNumber());

        // Already there with a file number, or adding them twice: refused.
        assertThrows(InvalidPatientDetailsException.class,
                () -> service.join(patient.getId(), laudium.getId(), "LD-2", UUID.randomUUID()));
        row = new PatientClinic(patient.getId(), laudium.getId(), null, ClinicJoinedHow.FROM_ANOTHER_CLINIC,
                Instant.now(), null);
        when(clinics.findByPatientIdAndFacilityId(patient.getId(), laudium.getId())).thenReturn(Optional.of(row));
        assertThrows(InvalidPatientDetailsException.class,
                () -> service.join(patient.getId(), laudium.getId(), null, UUID.randomUUID()));
    }

    @Test
    void aPharmacyCanNotHoldAPatientFile() {
        Facility pharmacy = facility("Central Pharmacy", FacilityType.PHARMACY);

        assertThrows(InvalidPatientDetailsException.class,
                () -> service.join(patient.getId(), pharmacy.getId(), "555", UUID.randomUUID()));
        assertThrows(InvalidPatientDetailsException.class,
                () -> service.registerAt(patient.getId(), pharmacy.getId(), null, null));
        verify(clinics, never()).save(any());
    }

    @Test
    void aVisitOpenedAtAClinicAddsItToTheirClinics() {
        when(clinics.addIfAbsent(any(), any(), any(), any(), any())).thenReturn(1);

        service.recordVisit(patient.getId(), laudium.getId(), UUID.randomUUID());

        verify(clinics).addIfAbsent(org.mockito.ArgumentMatchers.eq(patient.getId()),
                org.mockito.ArgumentMatchers.eq(laudium.getId()), org.mockito.ArgumentMatchers.eq("FIRST_VISIT"),
                any(), any());
    }

    @Test
    void aPharmacyVisitIsNotAClinicAndNothingFailsTheVisit() {
        Facility pharmacy = facility("Central Pharmacy", FacilityType.PHARMACY);

        service.recordVisit(patient.getId(), pharmacy.getId(), UUID.randomUUID());
        service.recordVisit(patient.getId(), UUID.randomUUID(), UUID.randomUUID()); // unknown facility
        service.recordVisit(null, laudium.getId(), UUID.randomUUID());

        verify(clinics, never()).addIfAbsent(any(), any(), any(), any(), any());
    }

    @Test
    void lookupFindsByEachIdentifierWithTheirClinics() {
        when(patients.findByMpiNumberIgnoreCase("dc-0000001")).thenReturn(Optional.of(patient));
        when(clinics.findByFileNumber("KP/10234")).thenReturn(List.of(new PatientClinic(patient.getId(),
                karenPark.getId(), "KP/10234", ClinicJoinedHow.REGISTERED_HERE, Instant.now(), null)));
        when(patients.findAllById(List.of(patient.getId()))).thenReturn(List.of(patient));
        when(patients.findFirstByAsylumNumberIgnoreCase("AS-1")).thenReturn(Optional.of(other));
        when(clinics.findByPatientIdIn(any())).thenReturn(List.of(
                new PatientClinic(patient.getId(), karenPark.getId(), "KP/10234", ClinicJoinedHow.REGISTERED_HERE,
                        Instant.parse("2026-01-01T00:00:00Z"), null),
                new PatientClinic(patient.getId(), laudium.getId(), null, ClinicJoinedHow.FROM_ANOTHER_CLINIC,
                        Instant.parse("2026-06-01T00:00:00Z"), null)));

        var byMpi = service.lookup(PatientClinicService.LookupBy.MPI_NUMBER, " dc-0000001 ");
        assertEquals(1, byMpi.size());
        assertEquals("Karen Park Clinic", byMpi.get(0).registeredAt().facilityName());
        assertEquals(List.of("Karen Park Clinic", "Laudium Clinic"),
                byMpi.get(0).clinics().stream().map(PatientClinicService.ClinicView::facilityName).toList());

        assertEquals(patient, service.lookup(PatientClinicService.LookupBy.FILE_NUMBER, "kp/10234").get(0).patient());
        // The passport lookup also matches an asylum / refugee permit number.
        assertEquals(other, service.lookup(PatientClinicService.LookupBy.PASSPORT_NUMBER, "AS-1").get(0).patient());
        assertTrue(service.lookup(PatientClinicService.LookupBy.ID_NUMBER, "  ").isEmpty());
    }
}
