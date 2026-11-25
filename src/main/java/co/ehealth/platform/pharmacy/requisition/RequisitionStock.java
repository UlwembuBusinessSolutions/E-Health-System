package co.ehealth.platform.pharmacy.requisition;

import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

// Stock at one location for a set of products, by lot: the store a
// requisition is issued from, or the demander's own location.
@Repository
public class RequisitionStock {

    private final EntityManager entityManager;

    public RequisitionStock(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @Transactional(readOnly = true)
    public Map<UUID, List<IssueAllocator.Lot>> lots(UUID locationId, Collection<UUID> productIds) {
        Map<UUID, List<IssueAllocator.Lot>> byProduct = new HashMap<>();
        if (locationId == null || productIds.isEmpty()) {
            return byProduct;
        }
        @SuppressWarnings("unchecked")
        List<Object[]> rows = entityManager.createNativeQuery("SELECT a.product_id, b.id, b.lot_number,"
                        + " CAST(b.expiry_date AS VARCHAR), a.quantity FROM pharmacy_stock_accounts a"
                        + " JOIN pharmacy_batches b ON b.id = a.batch_id"
                        + " WHERE a.location_id = :loc AND a.bucket = 'AVAILABLE' AND a.quantity > 0"
                        + " AND a.product_id IN (:ids)")
                .setParameter("loc", locationId).setParameter("ids", productIds).getResultList();
        for (Object[] r : rows) {
            String expiry = (String) r[3];
            byProduct.computeIfAbsent((UUID) r[0], k -> new ArrayList<>()).add(new IssueAllocator.Lot((UUID) r[1],
                    (String) r[2], expiry == null ? null : LocalDate.parse(expiry), ((Number) r[4]).longValue()));
        }
        return byProduct;
    }

    /** All stock held, expired included: what a ward has on its shelves. */
    public Map<UUID, Long> onHand(UUID locationId, Collection<UUID> productIds) {
        Map<UUID, Long> totals = new HashMap<>();
        lots(locationId, productIds).forEach((productId, lots) ->
                totals.put(productId, lots.stream().mapToLong(IssueAllocator.Lot::available).sum()));
        return totals;
    }

    /** Stock that can still be issued today: expired lots left out. */
    public Map<UUID, Long> usable(UUID locationId, Collection<UUID> productIds, LocalDate today) {
        Map<UUID, Long> totals = new HashMap<>();
        lots(locationId, productIds).forEach((productId, lots) -> totals.put(productId,
                IssueAllocator.usable(lots, today).stream().mapToLong(IssueAllocator.Lot::available).sum()));
        return totals;
    }
}
