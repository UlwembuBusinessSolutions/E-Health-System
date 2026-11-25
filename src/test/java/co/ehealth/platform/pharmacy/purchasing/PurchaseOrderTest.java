package co.ehealth.platform.pharmacy.purchasing;

import co.ehealth.platform.pharmacy.purchasing.PurchaseOrder.Header;
import co.ehealth.platform.pharmacy.purchasing.PurchaseOrder.LineInput;
import co.ehealth.platform.pharmacy.purchasing.PurchaseOrder.Person;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PurchaseOrderTest {

    private static final Instant NOW = Instant.parse("2026-11-24T08:00:00Z");
    private static final Person BUYER = new Person(UUID.randomUUID(), "Precious Nkuna");
    private static final Person APPROVER = new Person(UUID.randomUUID(), "Karabo Mahlatsi");
    private static final UUID TLD = UUID.randomUUID();
    private static final UUID ABC_3TC = UUID.randomUUID();
    private static final Header HEADER = new Header(OrderType.DEPOT, UUID.randomUUID(), null,
            LocalDate.of(2026, 11, 28), new BigDecimal("25.50"), null);

    private PurchaseOrder order;

    @BeforeEach
    void draft() {
        order = new PurchaseOrder("PO-000001", UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), HEADER,
                List.of(new LineInput(TLD, 10, 30, new BigDecimal("183.75"), null),
                        new LineInput(ABC_3TC, 6, 28, new BigDecimal("130.33"), null)),
                BUYER, NOW);
        order.getLines().forEach(line -> ReflectionTestUtils.setField(line, "id", UUID.randomUUID()));
    }

    private UUID lineOf(UUID productId) {
        return order.getLines().stream().filter(l -> l.getProductId().equals(productId)).findFirst().orElseThrow()
                .getId();
    }

    private Map<UUID, Integer> approve(int tldPacks, int abcPacks) {
        Map<UUID, Integer> packs = new HashMap<>();
        packs.put(lineOf(TLD), tldPacks);
        packs.put(lineOf(ABC_3TC), abcPacks);
        return packs;
    }

    @Test
    void aDraftIsPricedPerPackAndItsTotalIncludesTheCharges() {
        assertEquals(PurchaseOrderStatus.DRAFT, order.getStatus());
        assertEquals(300, order.getLines().get(0).getQuantity());
        assertEquals(new BigDecimal("2619.48"), order.linesValue());
        assertEquals(new BigDecimal("2644.98"), order.total());
    }

    @Test
    void editingADraftKeepsTheLineOfAProductThatStays() {
        PurchaseOrderLine tld = order.getLines().get(0);
        order.editDraft(order.getSupplierId(), HEADER,
                List.of(new LineInput(TLD, 4, 30, new BigDecimal("183.75"), "Outbreak")), NOW);
        assertEquals(1, order.getLines().size());
        assertSame(tld, order.getLines().get(0));
        assertEquals(4, tld.getPacks());
        assertEquals(120, tld.getQuantity());
        assertEquals("Outbreak", tld.getAboveMaxReason());
    }

    @Test
    void savingADraftWithNothingNewReportsNoChangeAndKeepsItsUpdateTime() {
        Instant later = NOW.plusSeconds(600);
        boolean changed = order.editDraft(order.getSupplierId(), new Header(OrderType.DEPOT, HEADER.costCentreId(), null,
                        LocalDate.of(2026, 11, 28), new BigDecimal("25.5"), null),
                List.of(new LineInput(TLD, 10, 30, new BigDecimal("183.750"), null),
                        new LineInput(ABC_3TC, 6, 28, new BigDecimal("130.33"), null)), later);
        assertEquals(false, changed);
        assertEquals(NOW, order.getUpdatedAt());
        assertEquals(true, order.editDraft(order.getSupplierId(), HEADER,
                List.of(new LineInput(TLD, 9, 30, new BigDecimal("183.75"), null)), later));
        assertEquals(later, order.getUpdatedAt());
    }

    @Test
    void anOrderNeedsAtLeastOneLine() {
        assertThrows(InvalidPurchaseOrderException.class,
                () -> order.editDraft(order.getSupplierId(), HEADER, List.of(), NOW));
    }

    @Test
    void sendingForApprovalNeedsTheOrderTypeAndTheAccountWhenTheClinicUsesOne() {
        Header noTypeNoAccount = new Header(null, null, null, null, BigDecimal.ZERO, null);
        order.editDraft(order.getSupplierId(), noTypeNoAccount,
                List.of(new LineInput(TLD, 1, 30, BigDecimal.ONE, null)), NOW);
        assertThrows(InvalidPurchaseOrderException.class, () -> order.submit(false, NOW));
        order.editDraft(order.getSupplierId(), new Header(OrderType.DDV, null, null, null, BigDecimal.ZERO, null),
                List.of(new LineInput(TLD, 1, 30, BigDecimal.ONE, null)), NOW);
        assertThrows(InvalidPurchaseOrderException.class, () -> order.submit(true, NOW));
        order.submit(false, NOW);
        assertEquals(PurchaseOrderStatus.PENDING_APPROVAL, order.getStatus());
    }

    @Test
    void onlyADraftCanBeEdited() {
        order.submit(true, NOW);
        assertThrows(InvalidPurchaseOrderException.class, () -> order.editDraft(order.getSupplierId(), HEADER,
                List.of(new LineInput(TLD, 1, 30, BigDecimal.ONE, null)), NOW));
    }

    @Test
    void approvalRecordsApprovedPacksVoucherAndApproverAndTheTotalFollowsTheApprovedPacks() {
        order.submit(true, NOW);
        order.approve(approve(8, 6), "ULWPO2", APPROVER, NOW);
        assertEquals(PurchaseOrderStatus.APPROVED, order.getStatus());
        assertEquals("ULWPO2", order.getVoucherNumber());
        assertEquals("Karabo Mahlatsi", order.getApprovedByName());
        // 8 x 183.75 + 6 x 130.33 + 25.50: the same figure the list, page and print show.
        assertEquals(new BigDecimal("2277.48"), order.total());
    }

    @Test
    void approvalNeedsTheVoucherAndCanNotExceedWhatWasOrderedOrApproveNothing() {
        order.submit(true, NOW);
        assertThrows(InvalidPurchaseOrderException.class, () -> order.approve(approve(8, 6), null, APPROVER, NOW));
        assertThrows(InvalidPurchaseOrderException.class, () -> order.approve(approve(11, 6), "V1", APPROVER, NOW));
        assertThrows(InvalidPurchaseOrderException.class, () -> order.approve(approve(0, 0), "V1", APPROVER, NOW));
        Map<UUID, Integer> missingLine = new HashMap<>(Map.of(lineOf(TLD), 1));
        assertThrows(InvalidPurchaseOrderException.class, () -> order.approve(missingLine, "V1", APPROVER, NOW));
        assertEquals(PurchaseOrderStatus.PENDING_APPROVAL, order.getStatus());
    }

    @Test
    void aDraftCanNotBeApprovedOrPostedBeforeItIsSent() {
        assertThrows(InvalidPurchaseOrderException.class, () -> order.approve(approve(1, 1), "V1", APPROVER, NOW));
        assertThrows(InvalidPurchaseOrderException.class, () -> order.post(APPROVER, null, NOW));
    }

    @Test
    void postingSendsAnApprovedOrderAndDeliveryBecomesDue() {
        order.submit(true, NOW);
        order.approve(approve(8, 6), "ULWPO2", APPROVER, NOW);
        order.post(APPROVER, "orders@supplier.example", NOW);
        assertEquals(PurchaseOrderStatus.POSTED, order.getStatus());
        assertEquals(DeliveryStatus.AWAITING, order.getDeliveryStatus());
        assertEquals("orders@supplier.example", order.getSupplierEmailedTo());
        assertThrows(InvalidPurchaseOrderException.class, () -> order.post(APPROVER, null, NOW));
    }

    @Test
    void declineAndCancelOnlyBeforeADecision() {
        order.submit(true, NOW);
        order.decline("Wrong supplier", APPROVER, NOW);
        assertEquals(PurchaseOrderStatus.DECLINED, order.getStatus());
        assertEquals("Wrong supplier", order.getDeclineReason());
        assertThrows(InvalidPurchaseOrderException.class, () -> order.cancel(null, BUYER, NOW));
        assertThrows(InvalidPurchaseOrderException.class, () -> order.decline("Again", APPROVER, NOW));
    }

    @Test
    void anApprovedOrderCanNotBeCancelled() {
        order.submit(true, NOW);
        order.approve(approve(1, 1), "V1", APPROVER, NOW);
        assertThrows(InvalidPurchaseOrderException.class, () -> order.cancel("Changed my mind", BUYER, NOW));
    }
}
