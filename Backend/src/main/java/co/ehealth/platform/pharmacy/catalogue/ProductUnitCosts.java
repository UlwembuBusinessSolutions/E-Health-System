package co.ehealth.platform.pharmacy.catalogue;

import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

// What one stock unit of a product costs, from its catalogue pack cost. Pack
// cost is per pack; stock counted in tablets, capsules or single items is a
// share of a pack, so it is divided by the pack size. Without a pack size that
// share is unknown and the unit costs nothing, rather than every tablet
// costing a whole pack. Needs `p` (pharmacy_products) and `c`
// (pharmacy_product_catalogue) in scope.
@Repository
public class ProductUnitCosts {

    /** SQL for what quantitySql stock units cost; multiplies before dividing, so whole packs stay exact. */
    public static String costOfSql(String quantitySql) {
        return "COALESCE(COALESCE(c.pack_cost, 0) * " + quantitySql
                + " / CASE WHEN p.base_unit IN ('TABLET', 'CAPSULE', 'EACH')"
                + " THEN NULLIF(COALESCE(c.pack_size, p.pack_size), 0) ELSE 1 END, 0)";
    }

    private final EntityManager entityManager;

    public ProductUnitCosts(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @Transactional(readOnly = true)
    public Map<UUID, BigDecimal> forProducts(Collection<UUID> productIds) {
        Map<UUID, BigDecimal> costs = new HashMap<>();
        if (productIds.isEmpty()) {
            return costs;
        }
        @SuppressWarnings("unchecked")
        List<Object[]> rows = entityManager.createNativeQuery("SELECT p.id, " + costOfSql("1")
                        + " FROM pharmacy_products p LEFT JOIN pharmacy_product_catalogue c ON c.product_id = p.id"
                        + " WHERE p.id IN (:ids)")
                .setParameter("ids", productIds).getResultList();
        for (Object[] row : rows) {
            costs.put((UUID) row[0], ((BigDecimal) row[1]).setScale(4, java.math.RoundingMode.HALF_UP));
        }
        return costs;
    }
}
