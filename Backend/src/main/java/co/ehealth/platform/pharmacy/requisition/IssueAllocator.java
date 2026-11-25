package co.ehealth.platform.pharmacy.requisition;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

// Picks the batches to issue a quantity from: earliest expiry first, across
// as many batches as it takes, never an expired one, never more than a batch
// holds. Lots without an expiry go last.
public final class IssueAllocator {

    private IssueAllocator() {
    }

    public record Lot(UUID batchId, String lotNumber, LocalDate expiryDate, long available) {

        boolean usableOn(LocalDate today) {
            return available > 0 && (expiryDate == null || !expiryDate.isBefore(today));
        }
    }

    public record Allocation(UUID batchId, long quantity) {
    }

    public static final Comparator<Lot> EARLIEST_EXPIRY_FIRST = Comparator.comparing(Lot::expiryDate,
            Comparator.nullsLast(Comparator.naturalOrder()));

    public static List<Lot> usable(List<Lot> lots, LocalDate today) {
        return lots.stream().filter(lot -> lot.usableOn(today)).sorted(EARLIEST_EXPIRY_FIRST).toList();
    }

    public static List<Allocation> allocate(long wanted, List<Lot> lots, LocalDate today) {
        List<Allocation> allocations = new ArrayList<>();
        long remaining = wanted;
        for (Lot lot : usable(lots, today)) {
            if (remaining <= 0) {
                break;
            }
            long take = Math.min(remaining, lot.available());
            allocations.add(new Allocation(lot.batchId(), take));
            remaining -= take;
        }
        return allocations;
    }
}
