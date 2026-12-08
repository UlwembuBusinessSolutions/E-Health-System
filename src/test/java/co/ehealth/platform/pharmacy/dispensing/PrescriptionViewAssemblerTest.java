package co.ehealth.platform.pharmacy.dispensing;

import co.ehealth.platform.identity.User;
import co.ehealth.platform.patient.Patient;
import co.ehealth.platform.pharmacy.Prescription;
import co.ehealth.platform.pharmacy.PrescriptionItem;
import co.ehealth.platform.pharmacy.PrescriptionItemRepository;
import co.ehealth.platform.pharmacy.PrescriptionPurchaseItemRepository;
import co.ehealth.platform.pharmacy.PrescriptionStatus;
import co.ehealth.platform.pharmacy.stock.PharmacyBatch;
import co.ehealth.platform.pharmacy.stock.PharmacyBatchRepository;
import co.ehealth.platform.pharmacy.stock.PharmacyProductRepository;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static co.ehealth.platform.pharmacy.dispensing.DispensingTestData.item;
import static co.ehealth.platform.pharmacy.dispensing.DispensingTestData.prescription;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PrescriptionViewAssemblerTest {

    @Test
    void exposesEachDispensersIdentityAndAggregatesTheirQuantitiesByBatch() {
        PrescriptionItemRepository items = mock(PrescriptionItemRepository.class);
        ItemFactsLoader facts = mock(ItemFactsLoader.class);
        PartyDirectory parties = mock(PartyDirectory.class);
        PrescriptionPurchaseItemRepository purchases = mock(PrescriptionPurchaseItemRepository.class);
        PharmacyProductRepository products = mock(PharmacyProductRepository.class);
        DispenseAllocationRepository allocations = mock(DispenseAllocationRepository.class);
        PharmacyBatchRepository batches = mock(PharmacyBatchRepository.class);

        Prescription prescription = prescription();
        PrescriptionItem item = item(prescription, 10, DispensingTestData.PRODUCT_ID);
        item.recordDispensed(5);
        UUID batchId = UUID.randomUUID();
        UUID stockTx = UUID.randomUUID();
        Instant firstAt = Instant.parse("2026-12-01T09:00:00Z");
        Instant secondAt = firstAt.plusSeconds(60);
        Patient patient = patient();
        when(items.findByPrescriptionIdIn(List.of(prescription.getId()))).thenReturn(List.of(item));
        when(facts.load(List.of(prescription), List.of(item))).thenReturn(ItemFacts.NONE);
        when(parties.patients(anyCollection())).thenReturn(Map.of(prescription.getPatientId(), patient));
        when(parties.users(anyCollection())).thenReturn(Map.<UUID, User>of());
        when(purchases.findByPrescriptionIdIn(List.of(prescription.getId()))).thenReturn(List.of());
        when(allocations.findByPrescriptionItemIdInOrderByCreatedAtAsc(List.of(item.getId()))).thenReturn(List.of(
                new DispenseAllocation(item.getId(), batchId, 2, stockTx, UUID.randomUUID(), "Alex Nurse",
                        "Professional Nurse", null, firstAt),
                new DispenseAllocation(item.getId(), batchId, 1, stockTx, UUID.randomUUID(), "Alex Nurse",
                        "Professional Nurse", null, secondAt),
                new DispenseAllocation(item.getId(), batchId, 2, stockTx, UUID.randomUUID(), "Bea Pharmacist",
                        "Pharmacist", "SAPC-123", secondAt.plusSeconds(60))));
        PharmacyBatch batch = mock(PharmacyBatch.class);
        when(batch.getId()).thenReturn(batchId);
        when(batch.getLotNumber()).thenReturn("LOT-7");
        when(batch.getExpiryDate()).thenReturn(LocalDate.parse("2027-09-30"));
        when(batches.findAllById(List.of(batchId))).thenReturn(List.of(batch));

        PrescriptionViewAssembler assembler = new PrescriptionViewAssembler(items, facts, parties, purchases, products,
                allocations, batches);
        PrescriptionItemResponse response = assembler.assemble(prescription).items().getFirst();

        assertEquals(PrescriptionStatus.PENDING, response.status());
        assertEquals(2, response.dispensedLots().size());
        assertEquals(3, response.dispensedLots().get(0).quantity());
        assertEquals("Alex Nurse", response.dispensedLots().get(0).dispensedByName());
        assertEquals("Professional Nurse", response.dispensedLots().get(0).dispensedByRole());
        assertEquals(2, response.dispensedLots().get(1).quantity());
        assertEquals("Bea Pharmacist", response.dispensedLots().get(1).dispensedByName());
        assertEquals("SAPC-123", response.dispensedLots().get(1).dispensedBySapcNumber());
    }

    private static Patient patient() {
        Patient patient = mock(Patient.class);
        when(patient.getFirstName()).thenReturn("Synthetic");
        when(patient.getLastName()).thenReturn("Patient");
        when(patient.getMpiNumber()).thenReturn("DEMO-1");
        return patient;
    }
}
