package co.ehealth.platform.pharmacy.count;

import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.pharmacy.stock.PharmacyProductRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static co.ehealth.platform.pharmacy.count.CountTestFixtures.CLOCK;
import static co.ehealth.platform.pharmacy.count.CountTestFixtures.draftCount;
import static co.ehealth.platform.pharmacy.count.CountTestFixtures.ledgerLine;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class StockCountBaselineTest {

    private final StockCountLookup lookup = mock(StockCountLookup.class);
    private final CountLotBalances lotBalances = mock(CountLotBalances.class);
    private final PharmacyStockCountLineRepository lineRepository = mock(PharmacyStockCountLineRepository.class);
    private final AuditLogService auditLogService = mock(AuditLogService.class);
    private final StockCountRecordingService service = new StockCountRecordingService(lookup, lotBalances,
            mock(FoundLotBatches.class), mock(PharmacyProductRepository.class), lineRepository, auditLogService,
            CLOCK);

    private PharmacyStockCount count;
    private final UUID productId = UUID.randomUUID();
    private final UUID actorId = UUID.randomUUID();

    @BeforeEach
    void openDraftCount() {
        count = draftCount(false);
        when(lookup.requireDraft(count.getId())).thenReturn(count);
    }

    private PharmacyStockCountLine lineFor(UUID batchId, String lot) {
        PharmacyStockCountLine line = ledgerLine(count, productId, batchId, lot);
        when(lookup.requireLine(count.getId(), line.getId())).thenReturn(line);
        return line;
    }

    @Test
    void baselineIsTheSystemBalanceAtTheMomentTheLineIsCounted() {
        UUID batchId = UUID.randomUUID();
        PharmacyStockCountLine line = lineFor(batchId, "LOT-A");
        when(lotBalances.balanceOf(count.getLocationId(), productId, batchId)).thenReturn(10L);

        service.recordCount(count.getId(), line.getId(), 8, actorId);

        assertEquals(10L, line.getBaselineQuantity());
        assertEquals(-2L, line.variance());
    }

    @Test
    void stockMovingAfterALineWasCountedNeverChangesItsVariance() {
        UUID batchA = UUID.randomUUID();
        UUID batchB = UUID.randomUUID();
        PharmacyStockCountLine lineA = lineFor(batchA, "LOT-A");
        PharmacyStockCountLine lineB = lineFor(batchB, "LOT-B");
        when(lotBalances.balanceOf(count.getLocationId(), productId, batchA)).thenReturn(10L);
        when(lotBalances.balanceOf(count.getLocationId(), productId, batchB)).thenReturn(20L);
        service.recordCount(count.getId(), lineA.getId(), 10, actorId);

        // Six units of lot A are dispensed while the rest of the shelf is still being counted.
        when(lotBalances.balanceOf(count.getLocationId(), productId, batchA)).thenReturn(4L);
        service.recordCount(count.getId(), lineB.getId(), 20, actorId);

        assertEquals(0L, lineA.variance());
        assertFalse(lineA.hasVariance());
        assertEquals(0L, lineB.variance());
    }

    @Test
    void recountingALineTakesAFreshBaseline() {
        UUID batchId = UUID.randomUUID();
        PharmacyStockCountLine line = lineFor(batchId, "LOT-A");
        when(lotBalances.balanceOf(count.getLocationId(), productId, batchId)).thenReturn(10L);
        service.recordCount(count.getId(), line.getId(), 9, actorId);

        when(lotBalances.balanceOf(count.getLocationId(), productId, batchId)).thenReturn(7L);
        service.recordCount(count.getId(), line.getId(), 7, actorId);

        assertEquals(7L, line.getBaselineQuantity());
        assertEquals(0L, line.variance());
    }

    @Test
    void foundLotHasZeroBaselineSoTheWholeQuantityIsTheVariance() {
        PharmacyStockCountLine found = PharmacyStockCountLine.forFoundLot(count.getId(), productId, "NEW-LOT",
                LocalDate.of(2027, 1, 31), 12, CLOCK.instant());

        assertTrue(found.isFoundInCount());
        assertEquals(0L, found.getBaselineQuantity());
        assertEquals(12L, found.variance());
    }

    @Test
    void negativeCountedQuantityIsRejected() {
        PharmacyStockCountLine line = lineFor(UUID.randomUUID(), "LOT-A");

        assertThrows(InvalidStockCountException.class,
                () -> service.recordCount(count.getId(), line.getId(), -1, actorId));
    }

    @Test
    void reasonCannotBeGivenBeforeTheLineIsCounted() {
        PharmacyStockCountLine line = lineFor(UUID.randomUUID(), "LOT-A");

        assertThrows(InvalidStockCountException.class,
                () -> service.recordReason(count.getId(), line.getId(), "Damaged in transit", actorId));
        verify(auditLogService, never()).append(any(), any(), any(), any(), any(), any(), any());
    }

    // A blind count hides the baseline until posting, so the audit entry
    // must not carry it (or the variance, which would give it away).
    @Test
    void recordingACountIsAuditedAgainstTheLineWithoutTheBaseline() throws Exception {
        UUID batchId = UUID.randomUUID();
        PharmacyStockCountLine line = lineFor(batchId, "LOT-A");
        when(lotBalances.balanceOf(count.getLocationId(), productId, batchId)).thenReturn(10L);

        service.recordCount(count.getId(), line.getId(), 8, actorId);

        ArgumentCaptor<String> details = ArgumentCaptor.forClass(String.class);
        verify(auditLogService).append(eq(actorId), eq(count.getFacilityId()), eq("STOCK_COUNT_QUANTITY_RECORDED"),
                eq("PharmacyStockCountLine"), eq(line.getId().toString()), isNull(), details.capture());
        JsonNode recorded = new ObjectMapper().readTree(details.getValue());
        assertEquals(8L, recorded.get("countedQuantity").asLong());
        assertEquals("LOT-A", recorded.get("lotNumber").asText());
        List<String> fields = new ArrayList<>();
        recorded.fieldNames().forEachRemaining(fields::add);
        assertEquals(List.of("countId", "productCode", "lotNumber", "countedQuantity"), fields);
    }

    @Test
    void varianceReasonIsAuditedWithTheReasonGiven() throws Exception {
        UUID batchId = UUID.randomUUID();
        PharmacyStockCountLine line = lineFor(batchId, "LOT-A");
        when(lotBalances.balanceOf(count.getLocationId(), productId, batchId)).thenReturn(10L);
        service.recordCount(count.getId(), line.getId(), 8, actorId);

        service.recordReason(count.getId(), line.getId(), "  Damaged in transit ", actorId);

        ArgumentCaptor<String> details = ArgumentCaptor.forClass(String.class);
        verify(auditLogService).append(eq(actorId), eq(count.getFacilityId()), eq("STOCK_COUNT_VARIANCE_EXPLAINED"),
                eq("PharmacyStockCountLine"), eq(line.getId().toString()), isNull(), details.capture());
        assertEquals("Damaged in transit", new ObjectMapper().readTree(details.getValue()).get("reason").asText());
    }
}
