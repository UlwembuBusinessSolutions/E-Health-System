package co.ehealth.platform.patient;

import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.facility.Facility;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

// Patient Registration's details beyond the core record (V62).
class PatientProfileServiceTest {

    private final PatientProfileRepository profiles = mock(PatientProfileRepository.class);
    private final PatientNextOfKinRepository kin = mock(PatientNextOfKinRepository.class);
    private final PatientFieldHistoryRepository history = mock(PatientFieldHistoryRepository.class);
    private final PatientRepository patients = mock(PatientRepository.class);
    private final PatientClinicService clinics = mock(PatientClinicService.class);
    private final List<PatientFieldHistory> historyRows = new ArrayList<>();

    private final PatientProfileService service = new PatientProfileService(profiles, kin, history, patients,
            clinics, mock(PermissionService.class), mock(AuditLogService.class),
            Clock.fixed(Instant.parse("2026-11-12T08:00:00Z"), ZoneOffset.UTC));

    private Facility clinic;
    private Patient patient;
    private Patient other;

    @BeforeEach
    void setUp() {
        clinic = new Facility("Karen Park Clinic", "KPC", FacilityType.CLINIC);
        ReflectionTestUtils.setField(clinic, "id", UUID.randomUUID());
        patient = patient("MPI-1", "Nomvula", "Dube", "8001015009087");
        other = patient("MPI-2", "Thabo", "Mokoena", "9001015009086");
        when(profiles.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(kin.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(history.save(any())).thenAnswer(inv -> {
            historyRows.add(inv.getArgument(0));
            return inv.getArgument(0);
        });
    }

    private Patient patient(String mpi, String first, String last, String idNumber) {
        Patient p = new Patient(mpi, first, last, LocalDate.of(1980, 1, 1), Gender.FEMALE, CitizenshipStatus.SA_CITIZEN,
                idNumber, "1 Main Road", "0821234567", null, null, null, null, null, null,
                Instant.parse("2026-01-01T00:00:00Z"));
        ReflectionTestUtils.setField(p, "id", UUID.randomUUID());
        when(patients.findById(p.getId())).thenReturn(Optional.of(p));
        return p;
    }

    private static PatientProfileDetails details(String postalCode, String alternative) {
        return new PatientProfileDetails(PersonTitle.MS, MaritalStatus.MARRIED, "Sepedi", "Christianity",
                PopulationGroup.BLACK_AFRICAN, "ZA", alternative, "Karenpark", "Pretoria", Province.GAUTENG, postalCode,
                "Ward 2", EmploymentStatus.EMPLOYED, "City of Tshwane", "Clerk", null, null, null, null, null, null,
                null, null, null, null);
    }

    // Only the employment details filled in.
    private static PatientProfileDetails employment(EmploymentStatus status, String employer, String occupation,
                                                    String workNumber, String street, String email, String country,
                                                    String province, String city, String suburb, String areaCode) {
        return new PatientProfileDetails(null, null, null, null, null, null, null, null, null, null, null, null,
                status, employer, occupation, workNumber, street, email, country, province, city, suburb, areaCode, null, null);
    }

    @Test
    void registrationSavesTheProfileAndNextOfKin() {
        service.createAtRegistration(patient.getId(), details("0118", "  "), List.of(new PatientProfileService.NextOfKinInput("Sipho", "Dube", NextOfKinRelationship.SPOUSE,
                        "0831234567", null)), UUID.randomUUID());

        verify(profiles).save(any());
        verify(kin).save(any());
        verify(history, never()).save(any());
    }

    @Test
    void badDetailsAreRefused() {
        UUID user = UUID.randomUUID();
        assertThrows(InvalidPatientDetailsException.class, () -> service.createAtRegistration(patient.getId(), details("12345", null), List.of(), user));
        assertThrows(InvalidPatientDetailsException.class, () -> service.createAtRegistration(patient.getId(), details("0118", "12"), List.of(), user));
        var four = new PatientProfileService.NextOfKinInput("A", "B", NextOfKinRelationship.FRIEND, "0831234567", null);
        assertThrows(InvalidPatientDetailsException.class, () -> service.createAtRegistration(patient.getId(), null, List.of(four, four, four, four), user));
    }

    @Test
    void anEditRecordsOnlyTheChangedDetailsInTheHistory() {
        PatientProfile existing = new PatientProfile(patient.getId());
        existing.apply(details("0118", null), null, Instant.now());
        when(profiles.findById(patient.getId())).thenReturn(Optional.of(existing));
        PatientProfileDetails changed = new PatientProfileDetails(PersonTitle.MS, MaritalStatus.DIVORCED, "Sepedi",
                "Christianity", PopulationGroup.BLACK_AFRICAN, "ZA", null, "Karenpark", "Pretoria", Province.GAUTENG,
                "0118", "Ward 2", EmploymentStatus.EMPLOYED, "City of Tshwane", "Clerk", null, null, null, null, null,
                null, null, null, null, null);

        service.update(patient.getId(), changed, "Divorce certificate seen", UUID.randomUUID());

        assertEquals(1, historyRows.size());
        PatientFieldHistory row = historyRows.get(0);
        assertEquals("profile.maritalStatus", ReflectionTestUtils.getField(row, "fieldName"));
        assertEquals("MARRIED", ReflectionTestUtils.getField(row, "oldValue"));
        assertEquals("DIVORCED", ReflectionTestUtils.getField(row, "newValue"));
        assertEquals("Divorce certificate seen", ReflectionTestUtils.getField(row, "reason"));
    }

    @Test
    void citizenshipFollowsTheIdNumber() {
        UUID user = UUID.randomUUID();
        // An SA citizen's citizenship is South Africa, filled in when left blank...
        service.createAtRegistration(patient.getId(), PatientProfileDetails.empty(), List.of(), user);
        verify(profiles).save(org.mockito.ArgumentMatchers.argThat(
                p -> "ZA".equals(p.details().citizenshipCountry())));
        // ...and can't be another country.
        assertThrows(InvalidPatientDetailsException.class, () -> service.createAtRegistration(patient.getId(), PatientProfileDetails.empty().withCitizenshipCountry("ZW"), List.of(), user));

        // A permanent resident is a citizen of another country.
        Patient resident = new Patient("MPI-3", "Tendai", "Moyo", LocalDate.of(1985, 5, 5), Gender.MALE,
                CitizenshipStatus.PERMANENT_RESIDENT, "8505055009181", "2 Main Road", "0821234500", null, null, null,
                null, null, null, Instant.parse("2026-01-01T00:00:00Z"));
        ReflectionTestUtils.setField(resident, "id", UUID.randomUUID());
        when(patients.findById(resident.getId())).thenReturn(Optional.of(resident));
        assertThrows(InvalidPatientDetailsException.class, () -> service.createAtRegistration(resident.getId(), PatientProfileDetails.empty().withCitizenshipCountry("za"), List.of(), user));
        service.createAtRegistration(resident.getId(), PatientProfileDetails.empty().withCitizenshipCountry("zw"), List.of(), user);
        verify(profiles).save(org.mockito.ArgumentMatchers.argThat(
                p -> "ZW".equals(p.details().citizenshipCountry())));
        // Not a real country code.
        assertThrows(InvalidPatientDetailsException.class, () -> service.createAtRegistration(resident.getId(), PatientProfileDetails.empty().withCitizenshipCountry("XX"), List.of(), user));
    }

    @Test
    void nonSouthAfricanAndNonDocumentedPatientsMustGiveTheirCitizenship() {
        UUID user = UUID.randomUUID();
        Patient foreign = new Patient("MPI-4", "Farai", "Ncube", LocalDate.of(1985, 1, 1), Gender.MALE,
                CitizenshipStatus.FOREIGN_NATIONAL, null, "1 Road", "0820000000", null, null, null, "FN1", null, null,
                Instant.now());
        ReflectionTestUtils.setField(foreign, "id", UUID.randomUUID());
        Patient undocumented = new Patient("MPI-5", "Thandi", "Unknown", LocalDate.of(1995, 1, 1), Gender.FEMALE,
                CitizenshipStatus.UNDOCUMENTED, null, "1 Road", "0820000001", null, null, null, null, null, null,
                Instant.now());
        ReflectionTestUtils.setField(undocumented, "id", UUID.randomUUID());
        when(patients.findById(foreign.getId())).thenReturn(Optional.of(foreign));
        when(patients.findById(undocumented.getId())).thenReturn(Optional.of(undocumented));

        // Both must say which country; a Non-South African can't be a citizen of South Africa...
        for (Patient p : List.of(foreign, undocumented)) {
            assertThrows(InvalidPatientDetailsException.class, () -> service.createAtRegistration(p.getId(), PatientProfileDetails.empty(), List.of(), user));
        }
        assertThrows(InvalidPatientDetailsException.class, () -> service.createAtRegistration(foreign.getId(), PatientProfileDetails.empty().withCitizenshipCountry("ZA"), List.of(), user));
        service.createAtRegistration(foreign.getId(), PatientProfileDetails.empty().withCitizenshipCountry("MW"), List.of(), user);
        // ...but a Non-Documented patient can be (South Africans without papers).
        service.createAtRegistration(undocumented.getId(), PatientProfileDetails.empty().withCitizenshipCountry("ZA"), List.of(), user);
        verify(profiles).save(org.mockito.ArgumentMatchers.argThat(p -> "MW".equals(p.details().citizenshipCountry())));
        verify(profiles).save(org.mockito.ArgumentMatchers.argThat(p -> p.getPatientId().equals(undocumented.getId())
                && "ZA".equals(p.details().citizenshipCountry())));
    }

    @Test
    void genderIsKeptApartFromSexAndAChangeIsInTheHistory() {
        PatientProfile existing = new PatientProfile(patient.getId());
        existing.apply(PatientProfileDetails.empty().withCitizenshipCountry("ZA"), null, Instant.now());
        when(profiles.findById(patient.getId())).thenReturn(Optional.of(existing));
        PatientProfileDetails nonBinary = new PatientProfileDetails(null, null, null, null, null, "ZA", null, null,
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                GenderIdentity.NON_BINARY, null);

        service.update(patient.getId(), nonBinary, "Patient asked", UUID.randomUUID());

        assertEquals(GenderIdentity.NON_BINARY, existing.details().genderIdentity());
        assertEquals(Gender.FEMALE, patient.getGender()); // the sex from the ID number is unchanged
        assertEquals(1, historyRows.size());
        assertEquals("profile.genderIdentity", ReflectionTestUtils.getField(historyRows.get(0), "fieldName"));
        assertEquals("NON_BINARY", ReflectionTestUtils.getField(historyRows.get(0), "newValue"));
    }

    @Test
    void employerDetailsAreOnlyKeptForAnEmployedPatient() {
        UUID user = UUID.randomUUID();
        assertThrows(InvalidPatientDetailsException.class, () -> service.createAtRegistration(patient.getId(), employment(EmploymentStatus.UNEMPLOYED, "City of Tshwane", null, null, null, null, null,
                        null, null, null, null), List.of(), user));
        assertThrows(InvalidPatientDetailsException.class, () -> service.createAtRegistration(patient.getId(), employment(null, null, null, null, null, null, "ZA", null, null, null, null), List.of(), user));

        service.createAtRegistration(patient.getId(), employment(EmploymentStatus.CASUAL,
                "Own spaza shop", "Shopkeeper", "0821112222", "5 Market Street", "owner@spaza.co.za", "za", "Gauteng",
                "Pretoria", "Mamelodi", "0122"), List.of(), user);
        verify(profiles).save(org.mockito.ArgumentMatchers.argThat(p -> "5 Market Street".equals(p.details().workAddress())
                && "ZA".equals(p.details().employerCountry()) && "Mamelodi".equals(p.details().employerSuburb())));
    }

    @Test
    void aWorkplaceAddressIsChecked() {
        UUID user = UUID.randomUUID();
        // Not one of the nine provinces, a 5-digit SA area code, a bad email, an unknown country.
        for (PatientProfileDetails bad : List.of(
                employment(EmploymentStatus.EMPLOYED, "X", null, null, null, null, "ZA", "Gauteng Province", null, null, null),
                employment(EmploymentStatus.EMPLOYED, "X", null, null, null, null, "ZA", "Gauteng", null, null, "01223"),
                employment(EmploymentStatus.EMPLOYED, "X", null, null, null, "not-an-email", null, null, null, null, null),
                employment(EmploymentStatus.EMPLOYED, "X", null, null, null, null, "QQ", null, null, null, null))) {
            assertThrows(InvalidPatientDetailsException.class, () -> service.createAtRegistration(patient.getId(), bad, List.of(), user));
        }
        // Provinces and area codes of other countries are their own.
        service.createAtRegistration(patient.getId(), employment(EmploymentStatus.EMPLOYED,
                "Harare Holdings", "Driver", null, "12 Samora Machel Ave", null, "zw", "Harare Province", "Harare",
                "Avondale", "00263"), List.of(), user);
        verify(profiles).save(org.mockito.ArgumentMatchers.argThat(p -> "ZW".equals(p.details().employerCountry())
                && "00263".equals(p.details().employerPostalCode())));
    }

    @Test
    void medicalAidsAlreadyGivenAreSuggestedMostUsedFirst() {
        when(patients.countMedicalAidProviders()).thenReturn(List.of(
                new Object[] {"GEMS", 5L},
                new Object[] {"Bonitas", 3L},
                new Object[] {"Hollard  Health", 2L},
                new Object[] {"gems ", 2L},
                new Object[] {"   ", 1L},
                new Object[] {"hollard health", 2L}));

        // "gems " joins GEMS (7) and "hollard health" joins Hollard Health (4),
        // shown the way most patients have it; blanks are dropped.
        assertEquals(List.of("GEMS", "Hollard Health", "Bonitas"), service.medicalAidProviders());
    }

    @Test
    void theLiveCheckNamesWhoAlreadyHasTheIdFileOrMobileNumber() {
        when(patients.findByIdNumber("9001015009086")).thenReturn(Optional.of(other));
        when(clinics.fileNumberOwner(eq(clinic.getId()), eq("777"))).thenReturn(other);
        when(patients.findTop5ByContactNumberAndArchivedFalse("0821234567")).thenReturn(List.of(patient, other));

        var check = service.check("9001015009086", clinic.getId(), "777", "0821234567");

        assertSame(other, check.idNumberRegisteredTo());
        assertSame(other, check.fileNumberUsedBy());
        assertEquals(2, check.contactNumberUsedBy().size());
        assertNull(service.check(null, null, null, null).idNumberRegisteredTo());
    }

    @Test
    void searchUnderstandsADateOfBirthTypedThreeWays() {
        assertEquals(LocalDate.of(1980, 1, 1), PatientService.parseSearchDate("1980-01-01"));
        assertEquals(LocalDate.of(1980, 1, 1), PatientService.parseSearchDate("01/01/1980"));
        assertEquals(LocalDate.of(1980, 1, 1), PatientService.parseSearchDate("01-01-1980"));
        assertNull(PatientService.parseSearchDate("Nomvula"));
    }
}
