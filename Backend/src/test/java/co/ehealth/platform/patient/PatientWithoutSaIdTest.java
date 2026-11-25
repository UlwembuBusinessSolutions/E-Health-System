package co.ehealth.platform.patient;

import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.core.tenant.Organization;
import co.ehealth.platform.core.tenant.OrganizationRepository;
import co.ehealth.platform.core.tenant.TenantContext;
import co.ehealth.platform.identity.DuplicateFieldException;
import co.ehealth.platform.identity.Gender;
import co.ehealth.platform.identity.PermissionService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

// Add New Patient's Nationality (V66): Non-South African and Non-Documented
// patients are registered without an SA ID number.
class PatientWithoutSaIdTest {

    private final PatientRepository patients = mock(PatientRepository.class);
    private final OrganizationRepository organizations = mock(OrganizationRepository.class);
    private final PatientService service = new PatientService(patients, mock(PatientFieldHistoryRepository.class),
            mock(AuditLogService.class), Clock.fixed(Instant.parse("2026-11-12T08:00:00Z"), ZoneOffset.UTC),
            mock(PermissionService.class), organizations);

    @BeforeEach
    void setUp() {
        TenantContext.setCurrentTenant("demo_clinic");
        Organization organization = mock(Organization.class);
        when(organization.getTenantCode()).thenReturn("DC");
        when(organizations.findBySchemaName("demo_clinic")).thenReturn(Optional.of(organization));
        when(patients.nextMpiSequenceValue()).thenReturn(42L);
        when(patients.save(any())).thenAnswer(inv -> {
            Patient saved = inv.getArgument(0);
            org.springframework.test.util.ReflectionTestUtils.setField(saved, "id", UUID.randomUUID());
            return saved;
        });
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    private static PatientService.RegisterPatientCommand command(String idNumber, String passport) {
        return new PatientService.RegisterPatientCommand("Tendai", "Moyo", idNumber, "2 Main Road", "0821234500",
                null, null, null, passport, passport == null ? null : LocalDate.of(2030, 1, 1));
    }

    private static PatientService.PatientIdentity identity(Nationality nationality, String asylum) {
        return new PatientService.PatientIdentity(nationality, LocalDate.of(1990, 6, 15), Gender.MALE, asylum);
    }

    @Test
    void aNonSouthAfricanIsRegisteredWithTheirPassportAndNoSaId() {
        Patient p = service.register(command(null, " FN123456 "), identity(Nationality.NON_SOUTH_AFRICAN, null),
                UUID.randomUUID());

        assertNull(p.getIdNumber());
        assertEquals(CitizenshipStatus.FOREIGN_NATIONAL, p.getCitizenshipStatus());
        assertEquals(LocalDate.of(1990, 6, 15), p.getDateOfBirth());
        assertEquals(Gender.MALE, p.getGender());
        assertEquals("FN123456", p.getPassportNumber());
        assertFalse(p.getCitizenshipStatus().hasSaIdNumber());
    }

    @Test
    void anAsylumOrRefugeePermitIsEnoughForANonSouthAfrican() {
        Patient p = service.register(command(null, null), identity(Nationality.NON_SOUTH_AFRICAN, "AS-2026-0001"),
                UUID.randomUUID());

        assertEquals("AS-2026-0001", p.getAsylumNumber());
        assertNull(p.getPassportNumber());
    }

    @Test
    void aNonDocumentedPatientNeedsOnlyTheirBirthDateAndSex() {
        Patient p = service.register(command(null, "IGNORED1"), identity(Nationality.NON_DOCUMENTED, "IGNORED2"),
                UUID.randomUUID());

        assertEquals(CitizenshipStatus.UNDOCUMENTED, p.getCitizenshipStatus());
        assertNull(p.getIdNumber());
        assertNull(p.getPassportNumber());
        assertNull(p.getAsylumNumber());
    }

    @Test
    void whatEachNationalityNeedsIsChecked() {
        UUID user = UUID.randomUUID();
        // A Non-South African without any document.
        assertThrows(InvalidPatientDetailsException.class, () -> service.register(command(null, null),
                identity(Nationality.NON_SOUTH_AFRICAN, null), user));
        // An SA ID number means South African.
        assertThrows(InvalidPatientDetailsException.class, () -> service.register(command("8001015009087", null),
                identity(Nationality.NON_DOCUMENTED, null), user));
        // No date of birth or sex.
        assertThrows(InvalidPatientDetailsException.class, () -> service.register(command(null, null),
                new PatientService.PatientIdentity(Nationality.NON_DOCUMENTED, null, Gender.FEMALE, null), user));
        assertThrows(InvalidPatientDetailsException.class, () -> service.register(command(null, null),
                new PatientService.PatientIdentity(Nationality.NON_DOCUMENTED, LocalDate.of(2000, 1, 1), null, null),
                user));
        // Born in the future.
        assertThrows(InvalidPatientDetailsException.class, () -> service.register(command(null, null),
                new PatientService.PatientIdentity(Nationality.NON_DOCUMENTED, LocalDate.of(2027, 1, 1), Gender.MALE,
                        null), user));
        verify(patients, never()).save(any());
    }

    @Test
    void aPassportOrPermitAlreadyRegisteredIsRefusedNamingWho() {
        Patient existing = new Patient("DC-0000007", "Farai", "Ncube", LocalDate.of(1985, 1, 1), Gender.MALE,
                CitizenshipStatus.FOREIGN_NATIONAL, null, "1 Road", "0820000000", null, null, null, "FN123456", null,
                null, Instant.now());
        when(patients.findFirstByPassportNumberIgnoreCase("fn123456")).thenReturn(Optional.of(existing));
        when(patients.findFirstByAsylumNumberIgnoreCase("AS-1")).thenReturn(Optional.of(existing));

        var passport = assertThrows(DuplicateFieldException.class, () -> service.register(command(null, "fn123456"),
                identity(Nationality.NON_SOUTH_AFRICAN, null), UUID.randomUUID()));
        var asylum = assertThrows(DuplicateFieldException.class, () -> service.register(command(null, null),
                identity(Nationality.NON_SOUTH_AFRICAN, "AS-1"), UUID.randomUUID()));

        assertEquals(true, passport.getMessage().contains("Farai Ncube (DC-0000007)"));
        assertEquals(true, asylum.getMessage().contains("Farai Ncube"));
    }

    @Test
    void aMissingIdNumberNeverMatchesAnotherPatient() {
        PatientRepository repository = mock(PatientRepository.class, org.mockito.Mockito.CALLS_REAL_METHODS);
        assertEquals(Optional.empty(), repository.findByIdNumber(null));
        assertEquals(Optional.empty(), repository.findByIdNumber("  "));
        assertFalse(repository.existsByIdNumber(null));
    }
}
