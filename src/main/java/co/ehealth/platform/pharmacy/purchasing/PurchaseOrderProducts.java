package co.ehealth.platform.pharmacy.purchasing;

import co.ehealth.platform.pharmacy.catalogue.ProductPackSizes;
import co.ehealth.platform.pharmacy.purchasing.PurchaseOrderRules.StockLevels;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

// What an order needs to know about its products at one clinic: name, how a
// pack is counted, the catalogue pack cost, and the clinic's stock levels.
// The SQL pieces are shared with the product picker so the screen and the
// save rules never disagree about stock.
@Component
class PurchaseOrderProducts {

    /** Stands in for "no order to leave out" so the SQL never binds an untyped null. */
    static final UUID NO_ORDER = new UUID(0L, 0L);

    private final EntityManager entityManager;

    PurchaseOrderProducts(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    record ProductFacts(UUID id, String name, String code, boolean active, int unitsPerPack, BigDecimal packCost,
                        StockLevels levels) {
    }

    /** Units in the clinic's stores (not what has been issued to wards). Needs product alias p and :facility. */
    static String onHandSql() {
        return "(SELECT COALESCE(SUM(a.quantity), 0) FROM pharmacy_stock_accounts a"
                + " JOIN pharmacy_stock_locations sl ON sl.id = a.location_id"
                + " WHERE a.product_id = p.id AND sl.facility_id = :facility AND sl.kind = 'STORE' AND a.quantity > 0)";
    }

    /**
     * Units still coming on the clinic's open orders (StockOnOrder's rule),
     * leaving out :excludeOrder (the order being edited).
     */
    static String onOrderSql() {
        return "(SELECT COALESCE(SUM(" + StockOnOrder.OWED_UNITS + "), 0)"
                + " FROM pharmacy_purchase_order_lines ol JOIN pharmacy_purchase_orders oo ON oo.id = ol.purchase_order_id"
                + " WHERE ol.product_id = p.id AND oo.facility_id = :facility AND oo.id <> :excludeOrder"
                + " AND " + StockOnOrder.OPEN_ORDER + ")";
    }

    /** The clinic's stocking row for the product; needs product alias p and :facility. */
    static String stockingJoin() {
        return " LEFT JOIN pharmacy_facility_products fp ON fp.product_id = p.id AND fp.facility_id = :facility"
                + " AND fp.active";
    }

    @Transactional(readOnly = true)
    Map<UUID, ProductFacts> facts(UUID facilityId, Collection<UUID> productIds, UUID excludeOrderId) {
        Map<UUID, ProductFacts> facts = new HashMap<>();
        if (productIds.isEmpty()) {
            return facts;
        }
        @SuppressWarnings("unchecked")
        List<Object[]> rows = entityManager.createNativeQuery("SELECT p.id, p.display_name, p.code, p.active,"
                        + " p.base_unit, COALESCE(c.pack_size, p.pack_size), COALESCE(c.pack_cost, 0),"
                        + " " + onHandSql() + ", " + onOrderSql() + ", fp.reorder_threshold, fp.target_quantity"
                        + " FROM pharmacy_products p LEFT JOIN pharmacy_product_catalogue c ON c.product_id = p.id"
                        + stockingJoin()
                        + " WHERE p.id IN (:ids)")
                .setParameter("ids", productIds).setParameter("facility", facilityId)
                .setParameter("excludeOrder", excludeOrderId == null ? NO_ORDER : excludeOrderId)
                .getResultList();
        for (Object[] r : rows) {
            int unitsPerPack = ProductPackSizes.unitsPerPack((String) r[4], toDecimal(r[5]));
            StockLevels levels = new StockLevels(((Number) r[7]).longValue(), ((Number) r[8]).longValue(),
                    toInteger(r[9]), toInteger(r[10]));
            facts.put((UUID) r[0], new ProductFacts((UUID) r[0], (String) r[1], (String) r[2], (Boolean) r[3],
                    unitsPerPack, toDecimal(r[6]), levels));
        }
        return facts;
    }

    static BigDecimal toDecimal(Object value) {
        if (value == null) {
            return null;
        }
        return value instanceof BigDecimal d ? d : new BigDecimal(value.toString());
    }

    static Integer toInteger(Object value) {
        return value == null ? null : ((Number) value).intValue();
    }
}
