package co.ehealth.platform.pharmacy.catalogue;

import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

// How many stock units one pack of a product holds, the one rule the Reorder
// sheet and purchase orders share (and ProductUnitCosts prices by): tablets,
// capsules and single items are counted loose, so a pack holds pack-size
// units (the catalogue's pack size, else the product's); anything else (a
// bottle, a vial, a sealed pack) is counted as whole packs.
@Repository
public class ProductPackSizes {

    private final EntityManager entityManager;

    public ProductPackSizes(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    public static int unitsPerPack(String baseUnit, BigDecimal packSize) {
        boolean countedLoose = "TABLET".equals(baseUnit) || "CAPSULE".equals(baseUnit) || "EACH".equals(baseUnit);
        if (!countedLoose || packSize == null || packSize.signum() <= 0) {
            return 1;
        }
        return Math.max(1, packSize.setScale(0, RoundingMode.HALF_UP).intValueExact());
    }

    @Transactional(readOnly = true)
    public Map<UUID, Integer> forProducts(Collection<UUID> productIds) {
        Map<UUID, Integer> sizes = new HashMap<>();
        if (productIds.isEmpty()) {
            return sizes;
        }
        @SuppressWarnings("unchecked")
        List<Object[]> rows = entityManager.createNativeQuery("SELECT p.id, p.base_unit, COALESCE(c.pack_size, p.pack_size)"
                        + " FROM pharmacy_products p LEFT JOIN pharmacy_product_catalogue c ON c.product_id = p.id"
                        + " WHERE p.id IN (:ids)")
                .setParameter("ids", productIds).getResultList();
        for (Object[] row : rows) {
            BigDecimal packSize = row[2] == null ? null : new BigDecimal(row[2].toString());
            sizes.put((UUID) row[0], unitsPerPack((String) row[1], packSize));
        }
        return sizes;
    }
}
