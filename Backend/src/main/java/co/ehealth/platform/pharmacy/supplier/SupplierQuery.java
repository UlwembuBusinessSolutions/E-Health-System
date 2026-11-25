package co.ehealth.platform.pharmacy.supplier;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

// What the supplier screens read beyond the supplier itself: clinic names,
// purchase order counts, default-supplier clinics, the products a supplier
// can be linked to, and its purchase orders.
@Service
public class SupplierQuery {

    @PersistenceContext
    private EntityManager entityManager;

    private final Clock clock;

    public SupplierQuery(Clock clock) {
        this.clock = clock;
    }

    /** Per supplier on a list page: its clinic, purchase orders and the clinics it is default for. */
    public record ListExtras(String clinicName, long purchaseOrders, List<String> defaultFor) {
        static final ListExtras NONE = new ListExtras(null, 0, List.of());
    }

    public record LinkableProduct(UUID id, String description, String icn, String ecn, String category,
                                  boolean active, boolean linked) {
    }

    public record PurchaseOrderRow(UUID id, String poNumber, String clinicName, int items, BigDecimal cost,
                                   Instant orderedAt, String orderedBy) {
    }

    public record Stats(long linkedProducts, long totalProducts, long purchaseOrders) {
    }

    @Transactional(readOnly = true)
    public Map<UUID, ListExtras> listExtras(Collection<UUID> supplierIds) {
        Map<UUID, ListExtras> extras = new HashMap<>();
        if (supplierIds.isEmpty()) {
            return extras;
        }
        @SuppressWarnings("unchecked")
        List<Object[]> rows = entityManager.createNativeQuery("SELECT s.id, f.name,"
                        + " (SELECT COUNT(*) FROM pharmacy_purchase_orders po WHERE po.supplier_id = s.id),"
                        + " (SELECT STRING_AGG(df.name, '|' ORDER BY df.name) FROM pharmacy_default_suppliers d"
                        + "   JOIN facilities df ON df.id = d.facility_id WHERE d.supplier_id = s.id)"
                        + " FROM pharmacy_suppliers s LEFT JOIN facilities f ON f.id = s.facility_id"
                        + " WHERE s.id IN (:ids)")
                .setParameter("ids", supplierIds).getResultList();
        for (Object[] r : rows) {
            String defaults = (String) r[3];
            extras.put((UUID) r[0], new ListExtras((String) r[1], ((Number) r[2]).longValue(),
                    defaults == null ? List.of() : List.of(defaults.split("\\|"))));
        }
        return extras;
    }

    @Transactional(readOnly = true)
    public ListExtras extras(UUID supplierId) {
        return listExtras(List.of(supplierId)).getOrDefault(supplierId, ListExtras.NONE);
    }

    @Transactional(readOnly = true)
    public Stats stats(UUID supplierId) {
        Object[] r = (Object[]) entityManager.createNativeQuery("SELECT"
                        + " (SELECT COUNT(*) FROM pharmacy_supplier_products sp JOIN pharmacy_products p"
                        + "   ON p.id = sp.product_id WHERE sp.supplier_id = :id),"
                        + " (SELECT COUNT(*) FROM pharmacy_products WHERE active),"
                        + " (SELECT COUNT(*) FROM pharmacy_purchase_orders WHERE supplier_id = :id)")
                .setParameter("id", supplierId).getSingleResult();
        return new Stats(((Number) r[0]).longValue(), ((Number) r[1]).longValue(), ((Number) r[2]).longValue());
    }

    // Every active product, plus inactive ones still linked, with whether
    // this supplier supplies it (Tshwane's Linked Products tab).
    @Transactional(readOnly = true)
    public List<LinkableProduct> products(UUID supplierId) {
        @SuppressWarnings("unchecked")
        List<Object[]> rows = entityManager.createNativeQuery("SELECT p.id, p.display_name, p.code, c.ecn,"
                        + " cat.label, p.active, sp.product_id IS NOT NULL"
                        + " FROM pharmacy_products p"
                        + " LEFT JOIN pharmacy_supplier_products sp ON sp.product_id = p.id AND sp.supplier_id = :id"
                        + " LEFT JOIN pharmacy_product_catalogue c ON c.product_id = p.id"
                        + " LEFT JOIN pharmacy_catalogue_lookups cat ON cat.id = c.category_id"
                        + " WHERE p.active OR sp.product_id IS NOT NULL"
                        + " ORDER BY LOWER(p.display_name), p.id")
                .setParameter("id", supplierId).getResultList();
        List<LinkableProduct> products = new ArrayList<>(rows.size());
        for (Object[] r : rows) {
            products.add(new LinkableProduct((UUID) r[0], (String) r[1], (String) r[2], (String) r[3],
                    (String) r[4], (Boolean) r[5], (Boolean) r[6]));
        }
        return products;
    }

    // The supplier's purchase orders placed between two dates (inclusive),
    // newest first. Cost is the order's own total, the figure every purchase
    // order screen shows: each line's approved (else ordered) packs at the pack
    // cost it was ordered at, plus the order's charges.
    @Transactional(readOnly = true)
    public List<PurchaseOrderRow> purchaseOrders(UUID supplierId, LocalDate from, LocalDate to) {
        Instant start = from.atStartOfDay(clock.getZone()).toInstant();
        Instant end = to.plusDays(1).atStartOfDay(clock.getZone()).toInstant();
        @SuppressWarnings("unchecked")
        List<Object[]> rows = entityManager.createNativeQuery("SELECT po.id, po.po_number, f.name,"
                        + " (SELECT COUNT(*) FROM pharmacy_purchase_order_lines l WHERE l.purchase_order_id = po.id),"
                        + " po.charges + (SELECT COALESCE(SUM(COALESCE(l.approved_packs, l.packs) * l.pack_cost), 0)"
                        + "   FROM pharmacy_purchase_order_lines l WHERE l.purchase_order_id = po.id),"
                        + " po.created_at, po.created_by_name"
                        + " FROM pharmacy_purchase_orders po JOIN facilities f ON f.id = po.facility_id"
                        + " WHERE po.supplier_id = :id AND po.created_at >= :start AND po.created_at < :end"
                        + " ORDER BY po.created_at DESC LIMIT 500")
                .setParameter("id", supplierId).setParameter("start", start).setParameter("end", end)
                .getResultList();
        List<PurchaseOrderRow> orders = new ArrayList<>(rows.size());
        for (Object[] r : rows) {
            orders.add(new PurchaseOrderRow((UUID) r[0], (String) r[1], (String) r[2], ((Number) r[3]).intValue(),
                    (BigDecimal) r[4], instant(r[5]), (String) r[6]));
        }
        return orders;
    }

    private static Instant instant(Object value) {
        if (value instanceof Instant i) {
            return i;
        }
        if (value instanceof OffsetDateTime o) {
            return o.toInstant();
        }
        return ((Timestamp) value).toInstant();
    }
}
