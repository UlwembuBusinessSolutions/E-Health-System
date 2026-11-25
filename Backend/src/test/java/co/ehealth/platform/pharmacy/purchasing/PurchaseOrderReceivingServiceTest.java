package co.ehealth.platform.pharmacy.purchasing;

import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.facility.Facility;
import co.ehealth.platform.facility.FacilityAccess;
import co.ehealth.platform.facility.FacilityRepository;
import co.ehealth.platform.pharmacy.PharmacyPeople;
import co.ehealth.platform.pharmacy.PharmacyTestData;
import co.ehealth.platform.pharmacy.purchasing.PurchaseOrder.Header;
import co.ehealth.platform.pharmacy.purchasing.PurchaseOrder.LineInput;
import co.ehealth.platform.pharmacy.purchasing.PurchaseOrder.Person;
import co.ehealth.platform.pharmacy.purchasing.PurchaseOrderReceivingService.BatchReceipt;
import co.ehealth.platform.pharmacy.purchasing.PurchaseOrderReceivingService.LineReceipt;
import co.ehealth.platform.pharmacy.purchasing.PurchaseOrderReceivingService.ReceiveCommand;
import co.ehealth.platform.pharmacy.stock.PharmacyProduct;
import co.ehealth.platform.pharmacy.stock.PharmacyProductRepository;
import co.ehealth.platform.pharmacy.stock.PharmacyReceipt;
import co.ehealth.platform.pharmacy.stock.PharmacyReceiptLineRepository;
import co.ehealth.platform.pharmacy.stock.PharmacyReceiptRepository;
import co.ehealth.platform.pharmacy.stock.PharmacyReceiptService;
import co.ehealth.platform.pharmacy.stock.PharmacyReceiptService.OrderLink;
import co.ehealth.platform.pharmacy.stock.PharmacyReceiptService.ReceiveStockCommand;
import co.ehealth.platform.pharmacy.stock.PharmacyStockTransaction;
import co.ehealth.platform.pharmacy.stock.PharmacyStockTransactionRepository;
import co.ehealth.platform.pharmacy.stock.PharmacyValidationException;
import co.ehealth.platform.pharmacy.stock.ReceiptFlagReason;
import co.ehealth.platform.pharmacy.stock.StaleRecordException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PurchaseOrderReceivingServiceTest {

    private static final Person RECEIVER = new Person(UUID.randomUUID(), "Zanele Mahlangu");
    private static final LocalDate EXPIRY = LocalDate.of(2028, 3, 31);

    private final PurchaseOrderRepository orderRepository = mock(PurchaseOrderRepository.class);
    private final FacilityRepository facilityRepository = mock(FacilityRepository.class);
    private final PharmacyReceiptService receiptService = mock(PharmacyReceiptService.class);
    private final PharmacyReceiptRepository receiptRepository = mock(PharmacyReceiptRepository.class);
    private final PharmacyStockTransactionRepository transactionRepository = mock(PharmacyStockTransactionRepository.class);
    private final PharmacyProductRepository productRepository = mock(PharmacyProductRepository.class);
    private final PurchaseOrderHistory history = mock(PurchaseOrderHistory.class);
    private final PurchaseOrderReceivingService service = new PurchaseOrderReceivingService(orderRepository,
            mock(FacilityAccess.class), facilityRepository, receiptService, receiptRepository,
            mock(PharmacyReceiptLineRepository.class), transactionRepository, productRepository, mock(PharmacyPeople.class),
            history, mock(AuditLogService.class), PharmacyTestData.CLOCK);

    private final UUID tldProduct = UUID.randomUUID();
    private final UUID abcProduct = UUID.randomUUID();
    private PurchaseOrder order;
    private UUID tld;
    private UUID abc;
    private PharmacyReceipt grn;

    @BeforeEach
    void setUp() {
        Person buyer = new Person(UUID.randomUUID(), "Precious Nkuna");
        order = new PurchaseOrder("PO-000112", UUID.randomUUID(), UUID.randomUUID(), null,
                new Header(OrderType.DEPOT, null, null, null, BigDecimal.ZERO, null),
                List.of(new LineInput(tldProduct, 8, 30, new BigDecimal("183.75"), null),
                        new LineInput(abcProduct, 6, 28, new BigDecimal("130.33"), null)), buyer, PharmacyTestData.CLOCK.instant());
        ReflectionTestUtils.setField(order, "id", UUID.randomUUID());
        order.getLines().forEach(line -> ReflectionTestUtils.setField(line, "id", UUID.randomUUID()));
        tld = order.getLines().get(0).getId();
        abc = order.getLines().get(1).getId();
        order.submit(false, PharmacyTestData.CLOCK.instant());
        order.approve(Map.of(tld, 8, abc, 6), "ULWPOTEST2", new Person(UUID.randomUUID(), "Karabo Mahlatsi"),
                PharmacyTestData.CLOCK.instant());
        order.post(buyer, null, PharmacyTestData.CLOCK.instant());
        when(orderRepository.findByIdForUpdate(order.getId())).thenReturn(Optional.of(order));

        Facility clinic = mock(Facility.class);
        when(clinic.isActive()).thenReturn(true);
        when(clinic.getTimezone()).thenReturn("Africa/Johannesburg");
        when(facilityRepository.findById(order.getFacilityId())).thenReturn(Optional.of(clinic));
        List<PharmacyProduct> products = List.of(product(tldProduct, "Dolutegravir"), product(abcProduct, "Abacavir"));
        when(productRepository.findAllById(any())).thenReturn(products);
        when(transactionRepository.findByIdempotencyKey(anyString())).thenReturn(Optional.empty());
        grn = mock(PharmacyReceipt.class);
        when(grn.getReceiptNumber()).thenReturn("GRN-000001");
        when(receiptService.receiveForOrder(any(), any(), anyString(), any(), any())).thenReturn(grn);
    }

    private static PharmacyProduct product(UUID id, String name) {
        PharmacyProduct product = mock(PharmacyProduct.class);
        when(product.getId()).thenReturn(id);
        when(product.getDisplayName()).thenReturn(name);
        when(product.isExpiryTracked()).thenReturn(true);
        return product;
    }

    private static BatchReceipt batch(String lot, int packs, int rejected, ReceiptFlagReason reason) {
        return new BatchReceipt(lot, EXPIRY, packs, rejected, reason, null, null, null, List.of(), null);
    }

    private ReceiveCommand delivery(List<LineReceipt> lines) {
        return new ReceiveCommand(order.getVersion(), " INV-112-A ", "Thabo Molefe", lines);
    }

    @Test
    void packsAreReceivedAsUnitsBatchByBatchAndRejectedUnitsAreFlagged() {
        service.receive(order.getId(), delivery(List.of(
                new LineReceipt(tld, List.of(batch("LOT-A", 4, 0, null), batch("LOT-B", 2, 1, ReceiptFlagReason.DAMAGED))),
                new LineReceipt(abc, List.of(batch("LOT-C", 6, 0, null))))), "key-1", RECEIVER);

        ArgumentCaptor<ReceiveStockCommand> command = ArgumentCaptor.forClass(ReceiveStockCommand.class);
        ArgumentCaptor<OrderLink> link = ArgumentCaptor.forClass(OrderLink.class);
        verify(receiptService).receiveForOrder(command.capture(), link.capture(), eq("key-1"), eq(RECEIVER.id()), eq(RECEIVER.name()));
        assertEquals("INV-112-A", command.getValue().invoiceNumber());
        assertEquals("PO-000112", command.getValue().sourceReference());
        assertEquals(order.getSupplierId(), command.getValue().supplierId());
        var lines = command.getValue().lines();
        assertEquals(List.of(120, 60, 168), lines.stream().map(l -> l.baseQuantity()).toList());
        assertNull(lines.get(0).flag());
        assertEquals(30, lines.get(1).flag().acceptedQuantity());
        assertEquals(List.of(tld, tld, abc), link.getValue().lines().stream().map(l -> l.purchaseOrderLineId()).toList());
        assertEquals("Thabo Molefe", link.getValue().checkedByName());

        // 5 of 8 TLD packs kept (one rejected), all 6 ABC: part received, the rejected pack still owed.
        assertEquals(3, order.getLines().get(0).outstandingPacks());
        assertEquals(0, order.getLines().get(1).outstandingPacks());
        assertEquals(DeliveryStatus.PART_RECEIVED, order.getDeliveryStatus());
        ArgumentCaptor<String> summary = ArgumentCaptor.forClass(String.class);
        verify(history).record(eq(order.getId()), eq(PurchaseOrderEvent.Kind.RECEIVED), eq(RECEIVER.name()), summary.capture());
        assertTrue(summary.getValue().startsWith("GRN-000001 · 2 lines · 11 packs · 1 rejected"), summary.getValue());
    }

    @Test
    void batchesTogetherCanNotTakeALinePastWhatIsOwed() {
        PharmacyValidationException refused = assertThrows(PharmacyValidationException.class, () -> service.receive(order.getId(),
                delivery(List.of(new LineReceipt(tld, List.of(batch("LOT-A", 5, 0, null), batch("LOT-B", 4, 0, null))))),
                "key-2", RECEIVER));
        assertTrue(refused.getMessage().contains("only 8 still owed"), refused.getMessage());
        verify(receiptService, never()).receiveForOrder(any(), any(), anyString(), any(), any());
    }

    @Test
    void rejectedPacksDoNotCountAgainstWhatIsOwed() {
        service.receive(order.getId(), delivery(List.of(new LineReceipt(tld,
                List.of(batch("LOT-A", 10, 2, ReceiptFlagReason.WRONG_ITEM))))), "key-3", RECEIVER);
        assertEquals(DeliveryStatus.PART_RECEIVED, order.getDeliveryStatus());
        assertEquals(0, order.getLines().get(0).outstandingPacks());
    }

    @Test
    void aRetriedSubmitReturnsTheGrnTheFirstAttemptMade() {
        PharmacyStockTransaction transaction = mock(PharmacyStockTransaction.class);
        UUID transactionId = UUID.randomUUID();
        when(transaction.getId()).thenReturn(transactionId);
        when(transactionRepository.findByIdempotencyKey("key-4")).thenReturn(Optional.of(transaction));
        when(receiptRepository.findByTransactionId(transactionId)).thenReturn(Optional.of(grn));
        when(grn.getPurchaseOrderId()).thenReturn(order.getId());
        assertSame(grn, service.receive(order.getId(), delivery(List.of()), "key-4", RECEIVER));
        verify(receiptService, never()).receiveForOrder(any(), any(), anyString(), any(), any());
    }

    @Test
    void theInvoiceOrDeliveryNoteNumberIsRequired() {
        assertThrows(PharmacyValidationException.class, () -> service.receive(order.getId(),
                new ReceiveCommand(order.getVersion(), "  ", null, List.of(new LineReceipt(tld, List.of(batch("L", 1, 0, null))))),
                "key-5", RECEIVER));
    }

    @Test
    void aPageFromBeforeTheLastChangeIsRefusedAsStale() {
        assertThrows(StaleRecordException.class, () -> service.receive(order.getId(),
                new ReceiveCommand(order.getVersion() - 1, "INV", null, List.of(new LineReceipt(tld, List.of(batch("L", 1, 0, null))))),
                "key-6", RECEIVER));
    }

    @Test
    void nothingEnteredIsRefused() {
        assertThrows(PharmacyValidationException.class, () -> service.receive(order.getId(),
                delivery(List.of(new LineReceipt(tld, List.of()))), "key-7", RECEIVER));
    }
}
