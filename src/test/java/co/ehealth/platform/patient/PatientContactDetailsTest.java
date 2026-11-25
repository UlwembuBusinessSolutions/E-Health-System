package co.ehealth.platform.patient;

import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.core.tenant.OrganizationRepository;
import co.ehealth.platform.identity.Gender;
import co.ehealth.platform.identity.PermissionService;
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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

// Reception's edit of the patient's contact details and medical aid.
class PatientContactDetailsTest {

    private final PatientRepository patients = mock(PatientRepository.class);
    private final PatientFieldHistoryRepository history = mock(PatientFieldHistoryRepository.class);
    private final PatientService service = new PatientService(patients, history, mock(AuditLogService.class),
            Clock.fixed(Instant.parse("2026-11-17T08:00:00Z"), ZoneOffset.UTC), mock(PermissionService.class),
            mock(OrganizationRepository.class));

    private Patient patient() {
        Patient p = new Patient("DC-0000001", "Nomvula", "Dube", LocalDate.of(1980, 1, 1), Gender.FEMALE,
                CitizenshipStatus.SA_CITIZEN, "8001015009087", "1 Main Road", "0821234567", "old@mail.com", "GEMS",
                "G123", "A1234567", LocalDate.of(2030, 1, 1), null, Instant.now());
        ReflectionTestUtils.setField(p, "id", UUID.randomUUID());
        when(patients.findById(p.getId())).thenReturn(Optional.of(p));
        return p;
    }

    @Test
    @SuppressWarnings("unchecked")
    void receptionUpdatesContactDetailsAndMedicalAidWithTheReasonInTheHistory() {
        Patient p = patient();
        List<PatientFieldHistory> saved = new ArrayList<>();
        when(history.saveAll(anyList())).thenAnswer(inv -> {
            saved.addAll(inv.getArgument(0));
            return inv.getArgument(0);
        });

        service.updateContactDetails(p.getId(), new PatientService.ContactDetailsCommand("9 New Street", "0739998888",
                null, "Bonitas", "B555", "Moved to Laudium"), UUID.randomUUID());

        assertEquals("9 New Street", p.getAddress());
        assertEquals("0739998888", p.getContactNumber());
        assertNull(p.getEmail());
        assertEquals("Bonitas", p.getMedicalAidProvider());
        // Names and passport are an administrator's edit: untouched.
        assertEquals("Nomvula", p.getFirstName());
        assertEquals("A1234567", p.getPassportNumber());
        assertEquals(List.of("address", "contactNumber", "email", "medicalAidProvider", "medicalAidNumber"),
                saved.stream().map(h -> (String) ReflectionTestUtils.getField(h, "fieldName")).toList());
        assertEquals("Moved to Laudium", ReflectionTestUtils.getField(saved.get(0), "reason"));
    }

    @Test
    void anArchivedRecordCanNotBeChanged() {
        Patient p = patient();
        p.archive("Duplicate record", null, UUID.randomUUID(), Instant.now());

        assertThrows(PatientArchivedException.class, () -> service.updateContactDetails(p.getId(),
                new PatientService.ContactDetailsCommand("9 New Street", "0739998888", null, null, null, "x"),
                UUID.randomUUID()));
        verify(patients, never()).save(any());
    }
}
