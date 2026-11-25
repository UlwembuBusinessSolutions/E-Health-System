package co.ehealth.platform.pharmacy.purchasing;

import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

// Stock still coming to a clinic on its open purchase orders: the units ordered
// (or, once decided, approved) less what has been received. An order counts
// from the moment it is sent for approval until it is received in full or
// closed short; drafts, declined and cancelled orders owe nothing. One
// definition for the Reorder sheet, the order form's product picker and the
// order rules, so a suggestion never disagrees with what an order allows.
@Component
public class StockOnOrder {

    /** Units one line still owes; needs line alias ol. */
    static final String OWED_UNITS =
            "GREATEST(COALESCE(ol.approved_packs, ol.packs) * ol.pack_size - ol.received_units, 0)";

    /** Whether an order still counts as on order; needs order alias oo. */
    static final String OPEN_ORDER = "oo.status IN ('PENDING_APPROVAL', 'APPROVED', 'POSTED')"
            + " AND oo.delivery_status NOT IN ('RECEIVED', 'CLOSED_SHORT')";

    private final EntityManager entityManager;

    public StockOnOrder(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    /** Units on order per product at the clinic; products with nothing coming are left out. */
    @Transactional(readOnly = true)
    public Map<UUID, Long> byProduct(UUID facilityId) {
        @SuppressWarnings("unchecked")
        List<Object[]> rows = entityManager.createNativeQuery("SELECT ol.product_id, SUM(" + OWED_UNITS + ")"
                        + " FROM pharmacy_purchase_order_lines ol"
                        + " JOIN pharmacy_purchase_orders oo ON oo.id = ol.purchase_order_id"
                        + " WHERE oo.facility_id = :facility AND " + OPEN_ORDER
                        + " GROUP BY ol.product_id HAVING SUM(" + OWED_UNITS + ") > 0")
                .setParameter("facility", facilityId).getResultList();
        Map<UUID, Long> units = new HashMap<>();
        rows.forEach(r -> units.put((UUID) r[0], ((Number) r[1]).longValue()));
        return units;
    }
}
