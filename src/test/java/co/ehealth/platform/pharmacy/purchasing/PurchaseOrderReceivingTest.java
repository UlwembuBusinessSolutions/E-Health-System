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
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

// Receiving against an order: what it still owes per line, how deliveries
// move its delivery status, closing it short, and a reversed GRN. Mirrors
// order 112 on Tshwane preprod: 8 packs of 30 and 6 packs of 28 approved.
class PurchaseOrderReceivingTest {

    private static final Instant NOW = Instant.parse("2026-11-24T08:00:00Z");
    private static final Person BUYER = new Person(UUID.randomUUID(), "Precious Nkuna");
    private static final Person APPROVER = new Person(UUID.randomUUID(), "Karabo Mahlatsi");
    private static final UUID TLD = UUID.randomUUID();
    private static final UUID ABC = UUID.randomUUID();
    private static final UUID NOT_APPROVED = UUID.randomUUID();

    private PurchaseOrder order;
    private PurchaseOrderLine tld;
    private PurchaseOrderLine abc;

    @BeforeEach
    void posted() {
        order = new PurchaseOrder("PO-000112", UUID.randomUUID(), UUID.randomUUID(), null,
                new Header(OrderType.DEPOT, null, "ULWPOTEST2", LocalDate.of(2026, 11, 28), BigDecimal.ZERO, null),
                List.of(new LineInput(TLD, 10, 30, new BigDecimal("183.75"), null),
                        new LineInput(ABC, 6, 28, new BigDecimal("130.33"), null),
                        new LineInput(NOT_APPROVED, 2, 1, BigDecimal.TEN, null)),
                BUYER, NOW);
        order.getLines().forEach(line -> ReflectionTestUtils.setField(line, "id", UUID.randomUUID()));
        tld = line(TLD);
        abc = line(ABC);
        order.submit(false, NOW);
        order.approve(Map.of(tld.getId(), 8, abc.getId(), 6, line(NOT_APPROVED).getId(), 0), "ULWPOTEST2", APPROVER, NOW);
        order.post(BUYER, null, NOW);
    }

    private PurchaseOrderLine line(UUID productId) {
        return order.getLines().stream().filter(l -> l.getProductId().equals(productId)).findFirst().orElseThrow();
    }

    @Test
    void aPostedOrderOwesItsApprovedPacksAndIsAwaitingDelivery() {
        assertEquals(DeliveryStatus.AWAITING, order.getDeliveryStatus());
        assertEquals(8, tld.outstandingPacks());
        assertEquals(6, abc.outstandingPacks());
        assertEquals(0, line(NOT_APPROVED).outstandingPacks());
    }

    @Test
    void partOfTheOrderMakesItPartReceivedAndTheRestMakesItReceived() {
        order.receive(Map.of(tld.getId(), 5 * 30, abc.getId(), 6 * 28), NOW);
        assertEquals(DeliveryStatus.PART_RECEIVED, order.getDeliveryStatus());
        assertEquals(3, tld.outstandingPacks());
        assertEquals(5, tld.receivedPacks());
        assertTrue(abc.isFullyReceived());

        order.receive(Map.of(tld.getId(), 3 * 30), NOW);
        assertEquals(DeliveryStatus.RECEIVED, order.getDeliveryStatus());
        assertEquals(0, tld.outstandingPacks());
    }

    @Test
    void aLineCanNotTakeMoreThanItStillOwes() {
        order.receive(Map.of(tld.getId(), 5 * 30), NOW);
        // Tshwane accepted 4 against the 3 still owed; here it is refused.
        assertThrows(InvalidPurchaseOrderException.class, () -> order.receive(Map.of(tld.getId(), 4 * 30), NOW));
        assertEquals(5 * 30, tld.getReceivedUnits());
    }

    @Test
    void onlyAPostedOrderStillOwedSomethingCanBeReceived() {
        order.receive(Map.of(tld.getId(), 8 * 30, abc.getId(), 6 * 28), NOW);
        InvalidPurchaseOrderException received = assertThrows(InvalidPurchaseOrderException.class, order::requireReceivable);
        assertTrue(received.getMessage().contains("received in full"));

        PurchaseOrder draft = new PurchaseOrder("PO-000113", UUID.randomUUID(), UUID.randomUUID(), null,
                new Header(OrderType.DEPOT, null, null, null, BigDecimal.ZERO, null),
                List.of(new LineInput(TLD, 1, 30, BigDecimal.ONE, null)), BUYER, NOW);
        assertThrows(InvalidPurchaseOrderException.class, draft::requireReceivable);
    }

    @Test
    void closingShortStopsTheOrderOwingAndNeedsAReason() {
        order.receive(Map.of(tld.getId(), 5 * 30), NOW);
        assertThrows(InvalidPurchaseOrderException.class, () -> order.closeShort(null, BUYER, NOW));
        order.closeShort("Supplier is out of stock until March", BUYER, NOW);
        assertEquals(DeliveryStatus.CLOSED_SHORT, order.getDeliveryStatus());
        assertEquals("Supplier is out of stock until March", order.getCloseShortReason());
        assertThrows(InvalidPurchaseOrderException.class, order::requireReceivable);
        assertThrows(InvalidPurchaseOrderException.class, () -> order.closeShort("Again", BUYER, NOW));
    }

    @Test
    void aReceivedOrderCanNotBeClosedShort() {
        order.receive(Map.of(tld.getId(), 8 * 30, abc.getId(), 6 * 28), NOW);
        assertThrows(InvalidPurchaseOrderException.class, () -> order.closeShort("Too late", BUYER, NOW));
    }

    @Test
    void aReversedGrnIsOwedAgain() {
        order.receive(Map.of(tld.getId(), 8 * 30, abc.getId(), 6 * 28), NOW);
        order.unreceive(Map.of(tld.getId(), 3 * 30), NOW);
        assertEquals(DeliveryStatus.PART_RECEIVED, order.getDeliveryStatus());
        assertEquals(3, tld.outstandingPacks());
        order.unreceive(Map.of(tld.getId(), 5 * 30, abc.getId(), 6 * 28), NOW);
        assertEquals(DeliveryStatus.AWAITING, order.getDeliveryStatus());
        // never below nothing
        order.unreceive(Map.of(tld.getId(), 99), NOW);
        assertEquals(0, tld.getReceivedUnits());
    }

    @Test
    void reversingAGrnOnAnOrderClosedShortLeavesItClosed() {
        order.receive(Map.of(tld.getId(), 5 * 30), NOW);
        order.closeShort("Supplier won't deliver the rest", BUYER, NOW);
        order.unreceive(Map.of(tld.getId(), 5 * 30), NOW);
        assertEquals(DeliveryStatus.CLOSED_SHORT, order.getDeliveryStatus());
        assertFalse(tld.isFullyReceived());
    }
}
