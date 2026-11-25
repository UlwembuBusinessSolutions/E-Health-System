package co.ehealth.platform.pharmacy.purchasing;

import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.facility.Facility;
import co.ehealth.platform.facility.FacilityAccess;
import co.ehealth.platform.facility.FacilityAccessDeniedException;
import co.ehealth.platform.facility.FacilityRepository;
import co.ehealth.platform.pharmacy.PharmacyTestData;
import co.ehealth.platform.pharmacy.demander.CostCentreRepository;
import co.ehealth.platform.pharmacy.demander.CostCentreService;
import co.ehealth.platform.pharmacy.purchasing.PurchaseOrder.Person;
import co.ehealth.platform.pharmacy.purchasing.PurchaseOrderProducts.ProductFacts;
import co.ehealth.platform.pharmacy.purchasing.PurchaseOrderRules.StockLevels;
import co.ehealth.platform.pharmacy.purchasing.PurchaseOrderService.LineCommand;
import co.ehealth.platform.pharmacy.purchasing.PurchaseOrderService.SaveCommand;
import co.ehealth.platform.pharmacy.stock.PharmacyValidationException;
import co.ehealth.platform.pharmacy.supplier.PharmacySupplier;
import co.ehealth.platform.pharmacy.supplier.SupplierService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PurchaseOrderServiceTest {

    private final PurchaseOrderRepository orderRepository = mock(PurchaseOrderRepository.class);
    private final PurchaseOrderProducts products = mock(PurchaseOrderProducts.class);
    private final FacilityRepository facilityRepository = mock(FacilityRepository.class);
    private final FacilityAccess facilityAccess = mock(FacilityAccess.class);
    private final SupplierService supplierService = mock(SupplierService.class);
    private final CostCentreService costCentreService = mock(CostCentreService.class);
    private final PurchaseOrderNotifier notifier = mock(PurchaseOrderNotifier.class);
    private final PurchaseOrderApprovers approvers = mock(PurchaseOrderApprovers.class);
    private final PurchaseOrderService service = service(PharmacyTestData.CLOCK);

    private final UUID clinicId = UUID.randomUUID();
    private final UUID productId = UUID.randomUUID();
    private final Person buyer = new Person(UUID.randomUUID(), "Precious Nkuna");
    private final Person colleague = new Person(UUID.randomUUID(), "Thabo Molefe");
    private PharmacySupplier supplier;

    private PurchaseOrderService service(Clock clock) {
        PurchaseOrderChecks checks = new PurchaseOrderChecks(supplierService, mock(CostCentreRepository.class),
                products);
        return new PurchaseOrderService(orderRepository, products, checks, approvers, facilityRepository,
                facilityAccess, costCentreService, mock(PurchaseOrderHistory.class), notifier,
                mock(AuditLogService.class), clock);
    }

    @BeforeEach
    void setUp() {
        supplier = PharmacyTestData.supplier("Cipla Medpro");
        Facility clinic = mock(Facility.class);
        when(clinic.getId()).thenReturn(clinicId);
        when(clinic.isActive()).thenReturn(true);
        when(clinic.getTimezone()).thenReturn("Africa/Johannesburg");
        when(facilityRepository.findById(clinicId)).thenReturn(Optional.of(clinic));
        when(supplierService.get(supplier.getId())).thenReturn(supplier);
        when(orderRepository.nextOrderNumberValue()).thenReturn(42L);
        when(orderRepository.findByRequestId(any())).thenReturn(Optional.empty());
        when(orderRepository.saveAndFlush(any(PurchaseOrder.class))).thenAnswer(invocation -> {
            PurchaseOrder order = invocation.getArgument(0);
            ReflectionTestUtils.setField(order, "id", UUID.randomUUID());
            return order;
        });
        when(orderRepository.save(any(PurchaseOrder.class))).thenAnswer(invocation -> {
            PurchaseOrder order = invocation.getArgument(0);
            if (order.getId() == null) {
                ReflectionTestUtils.setField(order, "id", UUID.randomUUID());
            }
            return order;
        });
        stock(new StockLevels(100, 0, 40, 120));
    }

    private void stock(StockLevels levels) {
        product(true, levels);
    }

    private void product(boolean active, StockLevels levels) {
        when(products.facts(eq(clinicId), anyCollection(), any())).thenReturn(Map.of(productId,
                new ProductFacts(productId, "Abacavir/Lamivudine 600/300 mg", "ARV1010", active, 28,
                        new BigDecimal("130.33"), levels)));
    }

    /** A draft raised by the buyer, found by id from then on. */
    private PurchaseOrder draft() {
        return draftOf(1, "x");
    }

    private PurchaseOrder draftOf(int packs, String aboveMaxReason) {
        PurchaseOrder order = service.create(order(packs, aboveMaxReason, null, null), false, buyer);
        when(orderRepository.findById(order.getId())).thenReturn(Optional.of(order));
        return order;
    }

    private PurchaseOrder sent() {
        PurchaseOrder order = draft();
        service.submit(order.getId(), null, buyer);
        return order;
    }

    private SaveCommand order(int packs, String reason, String voucher, UUID requestId) {
        return new SaveCommand(requestId, clinicId, supplier.getId(), OrderType.DEPOT, null, voucher, null, null, null,
                List.of(new LineCommand(productId, packs, reason)));
    }

    @Test
    void linesArePricedAndSizedFromTheCatalogueAndNumberedFromTheSequence() {
        stock(new StockLevels(20, 0, 40, 120));
        PurchaseOrder order = service.create(order(1, null, null, null), false, buyer);
        assertEquals("PO-000042", order.getNumber());
        PurchaseOrderLine line = order.getLines().getFirst();
        assertEquals(28, line.getPackSize());
        assertEquals(28, line.getQuantity());
        assertEquals(new BigDecimal("130.33"), line.getPackCost());
        assertEquals(PurchaseOrderStatus.DRAFT, order.getStatus());
        verify(notifier, never()).submitted(any());
    }

    @Test
    void aDraftAboveTheMaximumSavesButNeedsAReasonToBeSent() {
        // 100 on hand, 120 max: 2 packs of 28 is a whole pack more than needed.
        when(costCentreService.requiresCostCentre(clinicId)).thenReturn(false);
        PurchaseOrder order = draftOf(2, null);
        assertEquals(PurchaseOrderStatus.DRAFT, order.getStatus());
        PharmacyValidationException refused = assertThrows(PharmacyValidationException.class,
                () -> service.submit(order.getId(), null, buyer));
        assertTrue(refused.getMessage().contains("above its maximum of 120"), refused.getMessage());
        assertEquals(PurchaseOrderStatus.DRAFT, order.getStatus());

        service.update(order.getId(), order(2, "Outbreak in the area", null, null), true, null, buyer);
        assertEquals("Outbreak in the area", order.getLines().getFirst().getAboveMaxReason());
        assertEquals(PurchaseOrderStatus.PENDING_APPROVAL, order.getStatus());
    }

    @Test
    void roundingTheLastPackUpNeedsNoReason() {
        // 100 on hand, 120 max: 20 short, so the one pack of 28 that covers it is fine.
        when(costCentreService.requiresCostCentre(clinicId)).thenReturn(false);
        PurchaseOrder order = draftOf(1, null);
        service.submit(order.getId(), null, buyer);
        assertEquals(PurchaseOrderStatus.PENDING_APPROVAL, order.getStatus());
    }

    @Test
    void aProductWithNoMaximumCanAlwaysBeOrdered() {
        stock(new StockLevels(0, 0, null, null));
        PurchaseOrder order = service.create(order(5, null, null, null), false, buyer);
        assertEquals(5, order.getLines().getFirst().getPacks());
    }

    @Test
    void aRetryWithTheSameRequestIdReturnsTheFirstOrderWithoutSavingAnother() {
        UUID requestId = UUID.randomUUID();
        PurchaseOrder earlier = mock(PurchaseOrder.class);
        when(orderRepository.findByRequestId(requestId)).thenReturn(Optional.of(earlier));
        assertSame(earlier, service.create(order(1, "x", null, requestId), true, buyer));
        verify(orderRepository, never()).saveAndFlush(any());
    }

    @Test
    void aVoucherAlreadyUsedIsRefused() {
        when(orderRepository.voucherTaken("ULWPO2", null)).thenReturn(true);
        assertThrows(PharmacyValidationException.class,
                () -> service.create(order(1, "x", " ULWPO2 ", null), false, buyer));
        verify(orderRepository, never()).saveAndFlush(any());
    }

    @Test
    void anInactiveSupplierOrAnotherClinicsSupplierIsRefused() {
        ReflectionTestUtils.setField(supplier, "facilityId", UUID.randomUUID());
        assertThrows(PharmacyValidationException.class, () -> service.create(order(1, "x", null, null), false, buyer));
        ReflectionTestUtils.setField(supplier, "facilityId", null);
        supplier.archive(PharmacyTestData.CLOCK.instant());
        assertThrows(PharmacyValidationException.class, () -> service.create(order(1, "x", null, null), false, buyer));
        verify(orderRepository, never()).saveAndFlush(any());
    }

    @Test
    void sendingForApprovalTellsTheApprovers() {
        when(costCentreService.requiresCostCentre(clinicId)).thenReturn(false);
        PurchaseOrder order = service.create(order(1, "x", null, null), true, buyer);
        assertEquals(PurchaseOrderStatus.PENDING_APPROVAL, order.getStatus());
        ArgumentCaptor<PurchaseOrder> notified = ArgumentCaptor.forClass(PurchaseOrder.class);
        verify(notifier).submitted(notified.capture());
        assertSame(order, notified.getValue());
    }

    @Test
    void aClinicThePersonIsNotAssignedToIsRefusedBeforeAnythingIsSaved() {
        doThrow(new FacilityAccessDeniedException()).when(facilityAccess).require(buyer.id(), clinicId);
        assertThrows(FacilityAccessDeniedException.class,
                () -> service.create(order(1, "x", null, null), false, buyer));
        verify(orderRepository, never()).saveAndFlush(any());
    }

    @Test
    void onlyThePersonWhoRaisedADraftCanChangeOrSendIt() {
        PurchaseOrder order = draft();
        PurchaseOrderForbiddenException refused = assertThrows(PurchaseOrderForbiddenException.class,
                () -> service.update(order.getId(), order(2, "x", null, null), false, null, colleague));
        assertEquals("Only Precious Nkuna, who raised this order, can change it.", refused.getMessage());
        assertThrows(PurchaseOrderForbiddenException.class, () -> service.submit(order.getId(), null, colleague));
        assertEquals(PurchaseOrderStatus.DRAFT, order.getStatus());
        assertEquals(1, order.getLines().getFirst().getPacks());
    }

    @Test
    void someoneWhoNeitherRaisedNorCanApproveAnOrderCanNotCancelIt() {
        PurchaseOrder order = draft();
        when(approvers.decisionRight(order, colleague.id()))
                .thenReturn(new PurchaseOrderApprovers.DecisionRight(false, "No SAPC registration"));
        assertThrows(PurchaseOrderForbiddenException.class,
                () -> service.cancel(order.getId(), null, null, colleague));
        assertEquals(PurchaseOrderStatus.DRAFT, order.getStatus());
    }

    @Test
    void cancellingADraftTellsNobodyButCancellingAWaitingOrderTellsTheApprovers() {
        PurchaseOrder draft = draft();
        service.cancel(draft.getId(), null, null, buyer);
        assertEquals(PurchaseOrderStatus.CANCELLED, draft.getStatus());
        verify(notifier, never()).withdrawn(any());

        PurchaseOrder waiting = sent();
        when(approvers.decisionRight(waiting, colleague.id()))
                .thenReturn(new PurchaseOrderApprovers.DecisionRight(true, null));
        service.cancel(waiting.getId(), "Ordered on the wrong account", null, colleague);
        assertEquals(PurchaseOrderStatus.CANCELLED, waiting.getStatus());
        verify(notifier).withdrawn(waiting);
    }

    @Test
    void sendingChecksAgainThatTheSupplierAndProductsAreStillInUse() {
        PurchaseOrder order = draft();
        supplier.archive(PharmacyTestData.CLOCK.instant());
        assertThrows(PharmacyValidationException.class, () -> service.submit(order.getId(), null, buyer));

        supplier.reactivate(PharmacyTestData.CLOCK.instant());
        product(false, new StockLevels(100, 0, 40, 120));
        PharmacyValidationException refused = assertThrows(PharmacyValidationException.class,
                () -> service.submit(order.getId(), null, buyer));
        assertTrue(refused.getMessage().contains("no longer active"));
        assertEquals(PurchaseOrderStatus.DRAFT, order.getStatus());
        verify(notifier, never()).submitted(any());
    }

    @Test
    void theExpectedDeliveryIsJudgedByTheClinicsDateNotTheServers() {
        // 23:30 UTC on 4 Oct is already 01:30 on 5 Oct in Johannesburg, so 4 Oct is in the past there.
        PurchaseOrderService lateEvening = service(Clock.fixed(Instant.parse("2026-10-04T23:30:00Z"), ZoneOffset.UTC));
        SaveCommand yesterdayThere = new SaveCommand(null, clinicId, supplier.getId(), OrderType.DEPOT, null, null,
                LocalDate.parse("2026-10-04"), null, null, List.of(new LineCommand(productId, 1, "x")));
        assertThrows(PharmacyValidationException.class, () -> lateEvening.create(yesterdayThere, false, buyer));
        SaveCommand todayThere = new SaveCommand(null, clinicId, supplier.getId(), OrderType.DEPOT, null, null,
                LocalDate.parse("2026-10-05"), null, null, List.of(new LineCommand(productId, 1, "x")));
        assertEquals(LocalDate.parse("2026-10-05"), lateEvening.create(todayThere, false, buyer).getExpectedDelivery());
    }
}
