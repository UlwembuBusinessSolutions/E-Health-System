package co.ehealth.platform.pharmacy.requisition;

import co.ehealth.platform.pharmacy.requisition.IssueAllocator.Allocation;
import co.ehealth.platform.pharmacy.requisition.IssueAllocator.Lot;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class IssueAllocatorTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 20);

    @Test
    void takesEarliestExpiryFirstAcrossBatches() {
        Lot later = new Lot(UUID.randomUUID(), "P6A03", LocalDate.of(2027, 6, 30), 25);
        Lot sooner = new Lot(UUID.randomUUID(), "P5K21", LocalDate.of(2026, 11, 28), 10);
        List<Allocation> picks = IssueAllocator.allocate(30, List.of(later, sooner), TODAY);
        assertEquals(List.of(new Allocation(sooner.batchId(), 10), new Allocation(later.batchId(), 20)), picks);
    }

    @Test
    void neverOffersAnExpiredBatchAndPutsUndatedBatchesLast() {
        Lot expired = new Lot(UUID.randomUUID(), "OLD", LocalDate.of(2026, 11, 19), 50);
        Lot undated = new Lot(UUID.randomUUID(), "N/A", null, 50);
        Lot dated = new Lot(UUID.randomUUID(), "D1", LocalDate.of(2027, 1, 31), 5);
        assertEquals(List.of(new Allocation(dated.batchId(), 5), new Allocation(undated.batchId(), 7)),
                IssueAllocator.allocate(12, List.of(expired, undated, dated), TODAY));
    }

    @Test
    void takesWhatThereIsWhenTheStoreIsShort() {
        Lot only = new Lot(UUID.randomUUID(), "P1", LocalDate.of(2027, 3, 1), 35);
        assertEquals(List.of(new Allocation(only.batchId(), 35)), IssueAllocator.allocate(60, List.of(only), TODAY));
        assertEquals(List.of(), IssueAllocator.allocate(10, List.of(), TODAY));
    }
}
