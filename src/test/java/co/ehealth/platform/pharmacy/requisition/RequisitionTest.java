package co.ehealth.platform.pharmacy.requisition;

import co.ehealth.platform.pharmacy.requisition.Requisition.Approval;
import co.ehealth.platform.pharmacy.requisition.Requisition.Header;
import co.ehealth.platform.pharmacy.requisition.Requisition.Person;
import co.ehealth.platform.pharmacy.requisition.Requisition.Placement;
import co.ehealth.platform.pharmacy.requisition.Requisition.PricedLine;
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
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RequisitionTest {

    private static final Instant NOW = Instant.parse("2026-11-20T08:00:00Z");
    private static final Person NURSE = new Person(UUID.randomUUID(), "Zanele Khumalo");
    private static final Person PHARMACIST = new Person(UUID.randomUUID(), "Karabo Sithole");
    private static final UUID PARACETAMOL = UUID.randomUUID();
    private static final UUID IBUPROFEN = UUID.randomUUID();
    private static final Header HEADER = new Header(RequisitionPriority.ROUTINE, LocalDate.of(2026, 11, 27), null);
    private static final Placement PLACEMENT = new Placement(UUID.randomUUID(), null);

    private Requisition requisition;

    @BeforeEach
    void draft() {
        requisition = new Requisition("RQ-000001", UUID.randomUUID(), UUID.randomUUID(), PLACEMENT, HEADER, NURSE, NOW);
        requisition.editDraft(HEADER, PLACEMENT, List.of(
                new PricedLine(PARACETAMOL, 60, new BigDecimal("6.15"), null),
                new PricedLine(IBUPROFEN, 26, new BigDecimal("12.40"), "Ward is low")), NOW);
        requisition.getLines().forEach(line -> ReflectionTestUtils.setField(line, "id", UUID.randomUUID()));
    }

    private UUID lineId(UUID productId) {
        return requisition.getLines().stream().filter(l -> l.getProductId().equals(productId)).findFirst()
                .orElseThrow().getId();
    }

    private void submit() {
        requisition.submit(HEADER, PLACEMENT, List.of(
                new PricedLine(PARACETAMOL, 60, new BigDecimal("6.15"), null),
                new PricedLine(IBUPROFEN, 26, new BigDecimal("12.40"), "Ward is low")), NOW);
    }

    @Test
    void editingADraftKeepsTheLineOfAProductThatStays() {
        RequisitionLine paracetamol = requisition.getLines().get(0);
        requisition.editDraft(HEADER, PLACEMENT, List.of(new PricedLine(PARACETAMOL, 40, new BigDecimal("6.15"), null)),
                NOW);
        assertEquals(1, requisition.getLines().size());
        assertSame(paracetamol, requisition.getLines().get(0));
        assertEquals(40, paracetamol.getRequestedQuantity());
    }

    @Test
    void submittingNeedsAtLeastOneLine() {
        assertThrows(InvalidRequisitionException.class, () -> requisition.submit(HEADER, PLACEMENT, List.of(), NOW));
    }

    @Test
    void aLineApprovedAtZeroStaysOnRecordAndValuesFollowTheApprovedQuantity() {
        submit();
        assertEquals(new BigDecimal("691.40"), requisition.requestedValue().setScale(2));
        requisition.approve(Map.of(lineId(PARACETAMOL), new Approval(60, null),
                lineId(IBUPROFEN), new Approval(0, "Ward has enough")), PHARMACIST, NOW);
        assertEquals(RequisitionStatus.APPROVED, requisition.getStatus());
        assertEquals(2, requisition.getLines().size());
        assertEquals("Ward has enough", requisition.line(lineId(IBUPROFEN)).getApproverNote());
        assertEquals(new BigDecimal("369.00"), requisition.value().setScale(2));
    }

    @Test
    void approvalNeedsEveryLineAtLeastOneAboveZeroAndNoMoreThanAsked() {
        submit();
        assertThrows(InvalidRequisitionException.class, () -> requisition.approve(
                Map.of(lineId(PARACETAMOL), new Approval(60, null)), PHARMACIST, NOW));
        assertThrows(InvalidRequisitionException.class, () -> requisition.approve(Map.of(
                lineId(PARACETAMOL), new Approval(0, null), lineId(IBUPROFEN), new Approval(0, null)), PHARMACIST, NOW));
        assertThrows(InvalidRequisitionException.class, () -> requisition.approve(Map.of(
                lineId(PARACETAMOL), new Approval(61, null), lineId(IBUPROFEN), new Approval(26, null)), PHARMACIST, NOW));
    }

    @Test
    void aShortIssueStaysOpenUntilTheRestIsIssuedOrClosed() {
        submit();
        requisition.approve(Map.of(lineId(PARACETAMOL), new Approval(60, null),
                lineId(IBUPROFEN), new Approval(26, null)), PHARMACIST, NOW);
        requisition.recordIssue(Map.of(lineId(PARACETAMOL), 35, lineId(IBUPROFEN), 26), NOW);
        assertEquals(RequisitionStatus.PART_ISSUED, requisition.getStatus());
        assertEquals(25, requisition.line(lineId(PARACETAMOL)).outstanding());

        assertThrows(InvalidRequisitionException.class,
                () -> requisition.recordIssue(Map.of(lineId(PARACETAMOL), 26), NOW));

        requisition.closeRemaining("Supplier out of stock", PHARMACIST, NOW);
        assertEquals(RequisitionStatus.ISSUED, requisition.getStatus());
        assertEquals(0, requisition.line(lineId(PARACETAMOL)).outstanding());
        assertEquals(25, requisition.line(lineId(PARACETAMOL)).getClosedQuantity());
        assertEquals("Supplier out of stock", requisition.getCloseReason());
        assertThrows(InvalidRequisitionException.class,
                () -> requisition.closeRemaining("Again", PHARMACIST, NOW));
    }

    @Test
    void issuingEverythingFinishesIt() {
        submit();
        requisition.approve(Map.of(lineId(PARACETAMOL), new Approval(60, null),
                lineId(IBUPROFEN), new Approval(0, null)), PHARMACIST, NOW);
        requisition.recordIssue(Map.of(lineId(PARACETAMOL), 60), NOW);
        assertEquals(RequisitionStatus.ISSUED, requisition.getStatus());
    }

    @Test
    void onlyASubmittedRequisitionCanBeDecidedAndOnlyBeforeThatCancelled() {
        assertThrows(InvalidRequisitionException.class, () -> requisition.decline("No", PHARMACIST, NOW));
        submit();
        requisition.decline("Not a requisition day", PHARMACIST, NOW);
        assertEquals(RequisitionStatus.DECLINED, requisition.getStatus());
        assertThrows(InvalidRequisitionException.class, () -> requisition.cancel(NOW));
        assertTrue(requisition.getDecidedByName().contains("Karabo"));
    }
}
