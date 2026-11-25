package co.ehealth.platform.patient;

import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.identity.Gender;
import co.ehealth.platform.identity.PermissionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

// Patient Registration -> Dependants (V65).
class PatientDependantServiceTest {

    private final PatientDependantRepository dependants = mock(PatientDependantRepository.class);
    private final PatientRepository patients = mock(PatientRepository.class);
    private final List<PatientDependant> saved = new ArrayList<>();
    // 12 Nov 2026 in Johannesburg.
    private final PatientDependantService service = new PatientDependantService(dependants, patients,
            mock(PermissionService.class), mock(AuditLogService.class),
            Clock.fixed(Instant.parse("2026-11-12T08:00:00Z"), ZoneOffset.UTC));
    private Patient patient;

    @BeforeEach
    void setUp() {
        patient = new Patient("MPI-1", "Nomvula", "Dube", LocalDate.of(1980, 1, 1), Gender.FEMALE,
                CitizenshipStatus.SA_CITIZEN, "8001015009087", "1 Main Road", "0821234567", null, null, null, null,
                null, null, Instant.parse("2026-01-01T00:00:00Z"));
        ReflectionTestUtils.setField(patient, "id", UUID.randomUUID());
        when(patients.findById(patient.getId())).thenReturn(Optional.of(patient));
        when(dependants.save(any())).thenAnswer(inv -> {
            saved.add(inv.getArgument(0));
            return inv.getArgument(0);
        });
    }

    private static PatientDependantService.DependantInput dependant(String idNumber, LocalDate born, Integer age,
                                                                    DependantRelationship relationship,
                                                                    String other, String code) {
        return new PatientDependantService.DependantInput("Lerato", "Dube", idNumber, born, age, relationship, other,
                code);
    }

    @Test
    void theIdNumberGivesTheDateOfBirthAndAge() {
        // The ID number in Tshwane's example: born 1 Jan 2005, so 21 in Nov 2026.
        service.createAtRegistration(patient.getId(),
                List.of(dependant("0501012438088", null, 99, DependantRelationship.NIECE, null, "23")), null);

        PatientDependant d = saved.get(0);
        assertEquals(LocalDate.of(2005, 1, 1), d.getDateOfBirth());
        assertFalse(d.isDateOfBirthEstimated());
        assertEquals(21, d.ageOn(service.today()));
        assertEquals("23", d.getDependantCode());
    }

    @Test
    void withoutAnIdTheAgeGivenAtTheDeskIsKeptAsAnEstimatedBirthDate() {
        service.createAtRegistration(patient.getId(),
                List.of(dependant(null, null, 7, DependantRelationship.CHILD, null, null),
                        dependant(null, LocalDate.of(2020, 3, 4), null, DependantRelationship.CHILD, null, null),
                        dependant(null, null, null, DependantRelationship.SPOUSE, null, null)), null);

        assertEquals(7, saved.get(0).ageOn(service.today()));
        assertTrue(saved.get(0).isDateOfBirthEstimated());
        assertEquals(LocalDate.of(2020, 3, 4), saved.get(1).getDateOfBirth());
        assertFalse(saved.get(1).isDateOfBirthEstimated());
        assertNull(saved.get(2).getDateOfBirth());
        assertNull(saved.get(2).ageOn(service.today()));
    }

    @Test
    void badDependantsAreRefused() {
        UUID id = patient.getId();
        for (PatientDependantService.DependantInput bad : List.of(
                dependant("0501012438089", null, null, DependantRelationship.NIECE, null, null),
                dependant(null, null, null, DependantRelationship.OTHER, " ", null),
                dependant(null, null, 130, DependantRelationship.CHILD, null, null),
                dependant(null, LocalDate.of(2030, 1, 1), null, DependantRelationship.CHILD, null, null),
                dependant(null, null, null, DependantRelationship.CHILD, null, "A1"),
                new PatientDependantService.DependantInput(" ", "Dube", null, null, null,
                        DependantRelationship.CHILD, null, null))) {
            assertThrows(InvalidPatientDetailsException.class,
                    () -> service.createAtRegistration(id, List.of(bad), null));
        }
        // Two dependants can't share a dependant code.
        assertThrows(InvalidPatientDetailsException.class, () -> service.createAtRegistration(id, List.of(
                dependant(null, null, 5, DependantRelationship.CHILD, null, "02"),
                dependant(null, null, 3, DependantRelationship.CHILD, null, "02")), null));
    }

    @Test
    void otherNeedsADescriptionWhichIsOnlyKeptForOther() {
        service.createAtRegistration(patient.getId(), List.of(
                dependant(null, null, 40, DependantRelationship.OTHER, "Godmother", null),
                dependant(null, null, 10, DependantRelationship.CHILD, "ignored", null)), null);

        assertEquals("Godmother", saved.get(0).getRelationshipOther());
        assertNull(saved.get(1).getRelationshipOther());
    }

    @Test
    void addingLaterChecksTheLimitAndTheCode() {
        when(dependants.existsByPatientIdAndDependantCode(patient.getId(), "01")).thenReturn(true);
        assertThrows(InvalidPatientDetailsException.class, () -> service.add(patient.getId(),
                dependant(null, null, 5, DependantRelationship.CHILD, null, "01"), UUID.randomUUID()));

        when(dependants.countByPatientId(patient.getId())).thenReturn((long) PatientDependantService.MAX_DEPENDANTS);
        assertThrows(InvalidPatientDetailsException.class, () -> service.add(patient.getId(),
                dependant(null, null, 5, DependantRelationship.CHILD, null, null), UUID.randomUUID()));
        verify(dependants, never()).save(any());
    }

    @Test
    void anotherPatientsDependantCanNotBeRemoved() {
        PatientDependant someoneElses = new PatientDependant(UUID.randomUUID(), "A", "B", null, null, false,
                DependantRelationship.CHILD, null, null, Instant.now(), null);
        UUID dependantId = UUID.randomUUID();
        when(dependants.findById(dependantId)).thenReturn(Optional.of(someoneElses));

        assertThrows(InvalidPatientDetailsException.class,
                () -> service.remove(patient.getId(), dependantId, UUID.randomUUID()));
        verify(dependants, never()).delete(any());
    }
}
