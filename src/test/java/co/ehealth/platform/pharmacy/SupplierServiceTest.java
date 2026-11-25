package co.ehealth.platform.pharmacy;

import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.facility.Facility;
import co.ehealth.platform.facility.FacilityRepository;
import co.ehealth.platform.pharmacy.stock.PharmacyValidationException;
import co.ehealth.platform.pharmacy.supplier.DefaultSupplier;
import co.ehealth.platform.pharmacy.supplier.DefaultSupplierRepository;
import co.ehealth.platform.pharmacy.supplier.InvalidSupplierStateException;
import co.ehealth.platform.pharmacy.supplier.PharmacySupplier;
import co.ehealth.platform.pharmacy.supplier.PharmacySupplierProductRepository;
import co.ehealth.platform.pharmacy.supplier.PharmacySupplierRepository;
import co.ehealth.platform.pharmacy.supplier.SupplierDetails;
import co.ehealth.platform.pharmacy.supplier.SupplierDuplicateDetector;
import co.ehealth.platform.pharmacy.supplier.SupplierService;
import co.ehealth.platform.pharmacy.supplier.SupplierType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class SupplierServiceTest {

    private final PharmacySupplierRepository supplierRepository = mock(PharmacySupplierRepository.class);
    private final DefaultSupplierRepository defaultRepository = mock(DefaultSupplierRepository.class);
    private final FacilityRepository facilityRepository = mock(FacilityRepository.class);
    private final AuditLogService auditLogService = mock(AuditLogService.class);
    private final SupplierService service = new SupplierService(supplierRepository,
            mock(PharmacySupplierProductRepository.class), defaultRepository, facilityRepository,
            mock(SupplierDuplicateDetector.class), auditLogService, PharmacyTestData.CLOCK);

    private final UUID actorId = UUID.randomUUID();
    private final UUID clinicId = UUID.randomUUID();
    private PharmacySupplier cipla;

    @BeforeEach
    void setUp() {
        cipla = PharmacyTestData.supplier("Cipla Medpro");
        when(supplierRepository.findById(cipla.getId())).thenReturn(Optional.of(cipla));
        when(supplierRepository.save(any(PharmacySupplier.class))).thenAnswer(invocation -> {
            PharmacySupplier supplier = invocation.getArgument(0);
            if (supplier.getId() == null) {
                ReflectionTestUtils.setField(supplier, "id", UUID.randomUUID());
            }
            return supplier;
        });
        Facility clinic = mock(Facility.class);
        when(clinic.getName()).thenReturn("Karen Park Clinic");
        when(facilityRepository.existsById(clinicId)).thenReturn(true);
        when(facilityRepository.findById(clinicId)).thenReturn(Optional.of(clinic));
        when(facilityRepository.findAllById(any())).thenReturn(List.of(clinic));
    }

    private SupplierDetails details(String name, String code, String email) {
        return new SupplierDetails(clinicId, name, " ADC ", code, SupplierType.DEPOT, " Thabo  Nkosi ",
                "011 555 0100", email, null,
                new SupplierDetails.Address("12 Main Rd", "Arcadia", "Pretoria", "0083", "South Africa"), null,
                SupplierDetails.Address.BLANK, "ABSA", "632005", "4071234567", "Cheque", true, null);
    }

    @Test
    void creatingASupplierIsCleanedAndAuditedInWordsWithTheAccountMasked() {
        PharmacySupplier created = service.create(details("  Adcock Ingram ", "AD100", "Orders@Adcock.co.za"),
                false, actorId);

        SupplierDetails saved = created.details();
        assertEquals("Adcock Ingram", saved.name());
        assertEquals("ADC", saved.shortName());
        assertEquals("Thabo Nkosi", saved.contactName());
        assertEquals("0115550100", saved.phone());
        assertEquals("orders@adcock.co.za", saved.email());
        assertTrue(saved.physicalAddress().isBlank());
        verify(auditLogService).append(eq(actorId), eq(clinicId), eq("SUPPLIER_CREATED"), eq("PharmacySupplier"),
                eq(created.getId().toString()), isNull(), argThat((String after) ->
                        after.contains("\"clinic\":\"Karen Park Clinic\"")
                                && after.contains("\"generalAddress\":\"12 Main Rd, Arcadia, Pretoria, 0083, South Africa\"")
                                && after.contains("\"bankAccountNumber\":\"••••4567\"")
                                && !after.contains("4071234567")));
    }

    @Test
    void theRequiredFieldsAndFormatsAreChecked() {
        assertThrows(PharmacyValidationException.class,
                () -> service.create(details("Adcock", null, "a@b.co"), false, actorId), "code required");
        assertThrows(PharmacyValidationException.class,
                () -> service.create(details("Adcock", "AD-1", "a@b.co"), false, actorId), "letters and numbers only");
        assertThrows(PharmacyValidationException.class,
                () -> service.create(details("Adcock", "AD1", "not-an-email"), false, actorId), "valid email");
        SupplierDetails noClinic = new SupplierDetails(null, "Adcock", null, "AD1", null, "Thabo", "0115550100",
                "a@b.co", null, null, null, null, null, null, null, null, false, null);
        assertThrows(PharmacyValidationException.class, () -> service.create(noClinic, false, actorId));
        SupplierDetails letterPhone = new SupplierDetails(clinicId, "Adcock", null, "AD1", null, "Thabo",
                "011-555", "a@b.co", null, null, null, null, null, null, null, null, false, null);
        assertThrows(PharmacyValidationException.class, () -> service.create(letterPhone, false, actorId));
        verifyNoInteractions(auditLogService);
    }

    @Test
    void codeAndEmailMustBeUnique() {
        PharmacySupplier other = PharmacyTestData.supplier("Other");
        when(supplierRepository.findByCodeIgnoreCase(argThat((String c) -> c != null && c.equalsIgnoreCase("AD100")))).thenReturn(List.of(other));
        when(supplierRepository.findByEmailIgnoreCase(anyString())).thenReturn(List.of());

        PharmacyValidationException ex = assertThrows(PharmacyValidationException.class,
                () -> service.create(details("Adcock", "AD100", "a@b.co"), false, actorId));
        assertTrue(ex.getMessage().contains("already exists"));
        assertTrue(service.availability("ad100", null, null).codeTaken());
        assertTrue(!service.availability("ad100", null, other.getId()).codeTaken(), "its own code is not a clash");
    }

    @Test
    void editIsAuditedWithOnlyTheChangedFieldsPlusTheName() {
        service.update(cipla.getId(), details("Cipla Medpro", "CIP1", "a@cipla.co.za"), null, false, null, actorId);
        SupplierDetails edited = new SupplierDetails(clinicId, "Cipla Medpro", "ADC", "CIP1", SupplierType.DIRECT,
                "Thabo Nkosi", "0115550100", "a@cipla.co.za", null, cipla.details().generalAddress(), null, null,
                "ABSA", "632005", "4071234567", "Cheque", true, null);

        service.update(cipla.getId(), edited, null, false, null, actorId);

        verify(auditLogService).append(eq(actorId), eq(clinicId), eq("SUPPLIER_UPDATED"), eq("PharmacySupplier"),
                eq(cipla.getId().toString()), eq("{\"name\":\"Cipla Medpro\",\"type\":\"DEPOT\"}"),
                eq("{\"name\":\"Cipla Medpro\",\"type\":\"DIRECT\"}"));
    }

    @Test
    void savingTheSameDetailsAgainRecordsNothing() {
        service.update(cipla.getId(), details("Cipla Medpro", "CIP1", "a@cipla.co.za"), null, false, null, actorId);
        service.update(cipla.getId(), details("Cipla Medpro", "CIP1", "a@cipla.co.za"), null, false, null, actorId);

        verify(auditLogService, org.mockito.Mockito.times(1)).append(any(), any(), eq("SUPPLIER_UPDATED"), any(),
                any(), any(), any());
    }

    @Test
    void makingASupplierInactiveEndsItsDefaultSupplierRoleAndIsAudited() {
        DefaultSupplier asDefault = new DefaultSupplier(clinicId, cipla.getId(), actorId, PharmacyTestData.CLOCK.instant());
        when(defaultRepository.findBySupplierId(cipla.getId())).thenReturn(List.of(asDefault));

        service.archive(cipla.getId(), actorId);
        service.reactivate(cipla.getId(), actorId);

        verify(defaultRepository).deleteAll(List.of(asDefault));
        verify(auditLogService).append(eq(actorId), isNull(), eq("SUPPLIER_ARCHIVED"), eq("PharmacySupplier"),
                eq(cipla.getId().toString()), isNull(),
                eq("{\"name\":\"Cipla Medpro\",\"noLongerDefaultFor\":\"Karen Park Clinic\"}"));
        verify(auditLogService).append(eq(actorId), isNull(), eq("SUPPLIER_REACTIVATED"), eq("PharmacySupplier"),
                eq(cipla.getId().toString()), isNull(), eq("{\"name\":\"Cipla Medpro\"}"));
    }

    @Test
    void aSaveMadeOverSomeoneElsesChangeIsRefused() {
        long opened = cipla.getVersion();
        ReflectionTestUtils.setField(cipla, "version", opened + 1);

        assertThrows(co.ehealth.platform.pharmacy.stock.StaleRecordException.class, () -> service.update(cipla.getId(),
                details("Cipla Medpro", "CIP1", "a@cipla.co.za"), null, false, opened, actorId));
        verify(auditLogService, never()).append(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void refusedReactivationOfAMergedSupplierLeavesNoAuditEntry() {
        cipla.archiveAsMergedInto(UUID.randomUUID(), PharmacyTestData.CLOCK.instant());

        assertThrows(InvalidSupplierStateException.class, () -> service.reactivate(cipla.getId(), actorId));

        verify(auditLogService, never()).append(any(), any(), any(), any(), any(), any(), any());
    }
}
