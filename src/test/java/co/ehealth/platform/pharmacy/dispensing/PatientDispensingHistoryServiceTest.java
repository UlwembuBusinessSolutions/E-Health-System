package co.ehealth.platform.pharmacy.dispensing;

import co.ehealth.platform.identity.PermissionService;
import co.ehealth.platform.patient.Patient;
import co.ehealth.platform.pharmacy.Prescription;
import co.ehealth.platform.pharmacy.PrescriptionItem;
import co.ehealth.platform.pharmacy.PrescriptionItemRepository;
import co.ehealth.platform.pharmacy.PrescriptionRepository;
import co.ehealth.platform.pharmacy.stock.PharmacyBatchRepository;
import co.ehealth.platform.pharmacy.stock.PharmacyProductRepository;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static co.ehealth.platform.pharmacy.dispensing.DispensingTestData.item;
import static co.ehealth.platform.pharmacy.dispensing.DispensingTestData.prescription;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PatientDispensingHistoryServiceTest {

    @Test
    void batchTraceReturnsPatientQuantityAndFrozenDispensingIdentity() {
        PermissionService permissions = mock(PermissionService.class);
        DispenseAllocationRepository allocations = mock(DispenseAllocationRepository.class);
        PrescriptionItemRepository items = mock(PrescriptionItemRepository.class);
        PrescriptionRepository prescriptions = mock(PrescriptionRepository.class);
        PharmacyBatchRepository batches = mock(PharmacyBatchRepository.class);
        PharmacyProductRepository products = mock(PharmacyProductRepository.class);
        PartyDirectory directory = mock(PartyDirectory.class);

        Prescription prescription = prescription();
        PrescriptionItem item = item(prescription, 4, DispensingTestData.PRODUCT_ID);
        UUID staffId = UUID.randomUUID();
        UUID batchId = UUID.randomUUID();
        UUID patientId = prescription.getPatientId();
        DispenseAllocation allocation = new DispenseAllocation(item.getId(), batchId, 3, UUID.randomUUID(), staffId,
                "A. Pharmacist", "PHARMACIST", "SAPC-12345", Instant.parse("2026-12-01T09:00:00Z"));
        ReflectionTestUtils.setField(allocation, "id", UUID.randomUUID());
        Patient patient = mock(Patient.class);
        when(patient.getId()).thenReturn(patientId);
        when(patient.getFirstName()).thenReturn("Test");
        when(patient.getLastName()).thenReturn("Patient");
        when(patient.getMpiNumber()).thenReturn("MPI-123");

        when(allocations.findByBatchIdOrderByCreatedAtDesc(batchId, PageRequest.of(0, 25)))
                .thenReturn(new PageImpl<>(List.of(allocation), PageRequest.of(0, 25), 1));
        when(items.findAllById(List.of(item.getId()))).thenReturn(List.of(item));
        when(prescriptions.findAllById(List.of(prescription.getId()))).thenReturn(List.of(prescription));
        when(directory.patients(Set.of(prescription.getPatientId())))
                .thenReturn(Map.of(patientId, patient));
        when(directory.users(Set.of(staffId))).thenReturn(Map.of());

        PatientDispensingHistoryService service = new PatientDispensingHistoryService(permissions, allocations, items,
                prescriptions, batches, products, directory);

        PatientDispensingHistoryService.BatchTracePage result = service.historyForBatch(batchId, 0, 25);

        assertEquals(1, result.totalItems());
        assertEquals("Test Patient", result.items().get(0).patientName());
        assertEquals(3, result.items().get(0).quantity());
        assertEquals("A. Pharmacist", result.items().get(0).dispensedByName());
        assertEquals("PHARMACIST", result.items().get(0).dispensedByRole());
        assertEquals("SAPC-12345", result.items().get(0).dispensedBySapcNumber());
    }
}
