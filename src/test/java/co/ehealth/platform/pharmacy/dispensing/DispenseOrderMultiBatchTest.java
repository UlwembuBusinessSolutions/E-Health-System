package co.ehealth.platform.pharmacy.dispensing;

import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.facility.FacilityRepository;
import co.ehealth.platform.identity.PermissionService;
import co.ehealth.platform.identity.StaffService;
import co.ehealth.platform.identity.UserRepository;
import co.ehealth.platform.pharmacy.Prescription;
import co.ehealth.platform.pharmacy.PrescriptionItem;
import co.ehealth.platform.pharmacy.PrescriptionItemRepository;
import co.ehealth.platform.pharmacy.PrescriptionService;
import co.ehealth.platform.visit.QueueService;
import co.ehealth.platform.visit.QueueTokenRepository;
import co.ehealth.platform.visit.VisitRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static co.ehealth.platform.pharmacy.dispensing.DispensingTestData.item;
import static co.ehealth.platform.pharmacy.dispensing.DispensingTestData.lot;
import static co.ehealth.platform.pharmacy.dispensing.DispensingTestData.prescription;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DispenseOrderMultiBatchTest {

    @Test
    void issuesOneMedicineAcrossEachSelectedBatchAndReturnsBothTraceDraws() {
        EntityManager em = mock(EntityManager.class);
        DispensingGuard guard = mock(DispensingGuard.class);
        PrescriptionItemRepository items = mock(PrescriptionItemRepository.class);
        DispenseAllocationService allocations = mock(DispenseAllocationService.class);
        PrescriptionService prescriptionService = mock(PrescriptionService.class);
        PrescriptionCollectionRepository collections = mock(PrescriptionCollectionRepository.class);
        PrescriptionRollup rollup = mock(PrescriptionRollup.class);
        QueueService queue = mock(QueueService.class);
        QueueTokenRepository tokens = mock(QueueTokenRepository.class);
        VisitRepository visits = mock(VisitRepository.class);
        FacilityRepository facilities = mock(FacilityRepository.class);
        UserRepository users = mock(UserRepository.class);
        StaffService staff = mock(StaffService.class);
        PermissionService permissions = mock(PermissionService.class);
        AuditLogService audit = mock(AuditLogService.class);

        Prescription prescription = prescription();
        PrescriptionItem item = item(prescription, 10, DispensingTestData.PRODUCT_ID);
        UUID userId = UUID.randomUUID();
        DispensingActor actor = new DispensingActor(userId, "Demo Pharmacist", "PHARMACIST", "SAPC-TEST");
        LotAvailability firstLot = lot("BATCH-EARLIER", "2027-05-31", 4);
        LotAvailability secondLot = lot("BATCH-LATER", "2027-09-30", 6);
        when(guard.requireDispenser(userId)).thenReturn(actor);
        when(guard.loadPrescription(prescription.getId())).thenReturn(prescription);
        when(items.findByPrescriptionId(prescription.getId())).thenReturn(List.of(item));
        when(allocations.dispense(eq(prescription), eq(item.getId()), any(), eq(actor))).thenAnswer(invocation -> {
            DispenseAllocationService.DispenseRequest request = invocation.getArgument(2);
            LotAvailability lot = request.batchId().equals(firstLot.batchId()) ? firstLot : secondLot;
            item.recordDispensed(request.quantity());
            return new DispenseAllocationService.DispenseOutcome(item,
                    List.of(new LotDraw(lot, request.quantity())));
        });
        when(collections.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        DispenseOrderService service = new DispenseOrderService(em, guard, items, allocations, prescriptionService,
                new CollectionRules(), collections, rollup, queue, tokens, visits, facilities, users, staff,
                permissions, audit, Clock.fixed(Instant.parse("2026-12-07T10:00:00Z"), ZoneOffset.UTC));
        DispenseOrderService.OrderInput input = new DispenseOrderService.OrderInput(List.of(
                new DispenseOrderService.OrderLine(item.getId(), null, null, false, null, null, List.of(
                        new DispenseOrderService.BatchAllocation(firstLot.batchId(), 4),
                        new DispenseOrderService.BatchAllocation(secondLot.batchId(), 6)))), null, null,
                WitnessCredentials.NONE);

        DispenseOrderService.OrderOutcome result = service.dispense(prescription.getId(), input, userId);

        assertEquals(1, result.issued().size());
        assertEquals(10, result.issued().get(0).quantity());
        assertEquals(0, result.issued().get(0).stillOwed());
        assertEquals(List.of(firstLot.batchId(), secondLot.batchId()),
                result.issued().get(0).lots().stream().map(draw -> draw.lot().batchId()).toList());
        assertEquals(List.of(4, 6), result.issued().get(0).lots().stream().map(LotDraw::quantity).toList());
        verify(allocations, times(2)).dispense(eq(prescription), eq(item.getId()), any(), eq(actor));
        verify(collections).save(any());
        verify(audit).append(eq(userId), eq(prescription.getFacilityId()), anyString(), anyString(), anyString(),
                any(), any());
    }
}
