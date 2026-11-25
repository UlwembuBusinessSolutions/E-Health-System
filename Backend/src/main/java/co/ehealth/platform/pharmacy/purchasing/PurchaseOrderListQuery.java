package co.ehealth.platform.pharmacy.purchasing;

import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

// The purchase order list: one page of orders and a count per status for the
// cards, always within the clinics the person may see. Counts ignore the
// status filter, so the cards show what each choice would give. A date range
// means days at each order's own clinic (its timezone), not the server's.
@Component
public class PurchaseOrderListQuery {

    static final int MAX_PAGE_SIZE = 100;
    /** Not a status of its own: posted orders still owed a delivery. */
    public static final String AWAITING_DELIVERY = "AWAITING_DELIVERY";
    /** Posted orders still owed a delivery whose expected delivery date (at the clinic) has passed. */
    public static final String OVERDUE = "OVERDUE";
    /** Posted orders that have had some, not all, of their stock. */
    public static final String PART_RECEIVED = "PART_RECEIVED";

    private static final String OWED = "o.status = 'POSTED' AND o.delivery_status IN ('AWAITING', 'PART_RECEIVED')";
    private static final String LATE = OWED + " AND o.expected_delivery < CAST(now() AT TIME ZONE f.timezone AS date)";

    /** Every query reads from these; the where clause may use o, s and f. */
    private static final String FROM = " FROM pharmacy_purchase_orders o"
            + " JOIN pharmacy_suppliers s ON s.id = o.supplier_id"
            + " JOIN facilities f ON f.id = o.facility_id";

    private final EntityManager entityManager;

    public PurchaseOrderListQuery(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    public record Filters(UUID facilityId, UUID supplierId, String status, OrderType orderType, LocalDate from,
                          LocalDate to, String q) {
    }

    public record Row(UUID id, String number, String clinic, String supplier, String supplierCode, OrderType orderType,
                      String voucherNumber, String account, int lines, BigDecimal total, Instant createdAt,
                      String createdByName, Instant postedAt, PurchaseOrderStatus status, DeliveryStatus deliveryStatus,
                      LocalDate expectedDelivery, boolean overdue, int owedPacks) {
    }

    public record Page(List<Row> items, int page, int size, long total, boolean hasMore, Map<String, Long> counts) {
    }

    @Transactional(readOnly = true)
    public Page list(Filters filters, Set<UUID> scope, int page, int size) {
        int pageSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        int pageNo = Math.max(page, 0);
        if (scope.isEmpty() || (filters.facilityId() != null && !scope.contains(filters.facilityId()))) {
            return new Page(List.of(), pageNo, pageSize, 0, false, emptyCounts());
        }
        Map<String, Object> params = new HashMap<>();
        String where = where(filters, scope, params);
        Map<String, Long> counts = counts(where, params);
        String statusClause = statusClause(filters.status());
        long total = ((Number) bind(entityManager.createNativeQuery("SELECT COUNT(*)" + FROM
                + " WHERE " + where + statusClause), params)
                .getSingleResult()).longValue();
        @SuppressWarnings("unchecked")
        List<Object[]> rows = bind(entityManager.createNativeQuery("SELECT o.id, o.po_number, f.name, s.name, s.code,"
                + " o.order_type, o.voucher_number, cc.account_number, cc.name,"
                + " (SELECT COUNT(*) FROM pharmacy_purchase_order_lines l WHERE l.purchase_order_id = o.id),"
                + " o.charges + (SELECT COALESCE(SUM(COALESCE(l.approved_packs, l.packs) * l.pack_cost), 0)"
                + "   FROM pharmacy_purchase_order_lines l WHERE l.purchase_order_id = o.id),"
                + " o.created_at, o.created_by_name, o.posted_at, o.status, o.delivery_status, o.expected_delivery,"
                + " (" + LATE + "),"
                + " CASE WHEN " + OWED + " THEN (SELECT COALESCE(SUM(GREATEST(COALESCE(l.approved_packs, l.packs) * l.pack_size"
                + "   - l.received_units, 0) / l.pack_size), 0) FROM pharmacy_purchase_order_lines l WHERE l.purchase_order_id = o.id)"
                + " ELSE 0 END"
                + FROM
                + " LEFT JOIN pharmacy_cost_centres cc ON cc.id = o.cost_centre_id"
                + " WHERE " + where + statusClause
                + " ORDER BY o.created_at DESC, o.id DESC LIMIT :limit OFFSET :offset"), params)
                .setParameter("limit", pageSize).setParameter("offset", pageNo * pageSize).getResultList();
        List<Row> items = new ArrayList<>(rows.size());
        for (Object[] r : rows) {
            items.add(new Row((UUID) r[0], (String) r[1], (String) r[2], (String) r[3], (String) r[4],
                    r[5] == null ? null : OrderType.valueOf((String) r[5]), (String) r[6],
                    r[7] == null ? null : r[7] + " · " + r[8], ((Number) r[9]).intValue(),
                    PurchaseOrderProducts.toDecimal(r[10]), instant(r[11]), (String) r[12], instant(r[13]),
                    PurchaseOrderStatus.valueOf((String) r[14]), DeliveryStatus.valueOf((String) r[15]),
                    localDate(r[16]), Boolean.TRUE.equals(r[17]),
                    ((Number) r[18]).intValue()));
        }
        return new Page(items, pageNo, pageSize, total, (long) (pageNo + 1) * pageSize < total, counts);
    }

    private String where(Filters f, Set<UUID> scope, Map<String, Object> params) {
        StringBuilder where = new StringBuilder("o.facility_id IN (:scope)");
        params.put("scope", scope);
        if (f.facilityId() != null) {
            where.append(" AND o.facility_id = :facility");
            params.put("facility", f.facilityId());
        }
        if (f.supplierId() != null) {
            where.append(" AND o.supplier_id = :supplier");
            params.put("supplier", f.supplierId());
        }
        if (f.orderType() != null) {
            where.append(" AND o.order_type = :orderType");
            params.put("orderType", f.orderType().name());
        }
        if (f.from() != null) {
            where.append(" AND CAST(o.created_at AT TIME ZONE f.timezone AS date) >= :fromDay");
            params.put("fromDay", f.from());
        }
        if (f.to() != null) {
            where.append(" AND CAST(o.created_at AT TIME ZONE f.timezone AS date) <= :toDay");
            params.put("toDay", f.to());
        }
        if (f.q() != null && !f.q().isBlank()) {
            where.append(" AND (LOWER(o.po_number) LIKE :q ESCAPE '\\' OR LOWER(COALESCE(o.voucher_number, '')) LIKE :q ESCAPE '\\'"
                    + " OR LOWER(s.name) LIKE :q ESCAPE '\\' OR LOWER(COALESCE(s.code, '')) LIKE :q ESCAPE '\\')");
            params.put("q", "%" + f.q().trim().toLowerCase(Locale.ROOT).replace("\\", "\\\\").replace("%", "\\%")
                    .replace("_", "\\_") + "%");
        }
        return where.toString();
    }

    private static String statusClause(String status) {
        if (status == null || status.isBlank() || "ALL".equals(status)) {
            return "";
        }
        if (AWAITING_DELIVERY.equals(status)) {
            return " AND " + OWED;
        }
        if (OVERDUE.equals(status)) {
            return " AND " + LATE;
        }
        if (PART_RECEIVED.equals(status)) {
            return " AND o.status = 'POSTED' AND o.delivery_status = 'PART_RECEIVED'";
        }
        return " AND o.status = '" + PurchaseOrderStatus.valueOf(status).name() + "'";
    }

    private Map<String, Long> counts(String where, Map<String, Object> params) {
        @SuppressWarnings("unchecked")
        List<Object[]> rows = bind(entityManager.createNativeQuery("SELECT o.status,"
                + " COUNT(*) FILTER (WHERE TRUE),"
                + " COUNT(*) FILTER (WHERE " + OWED + "),"
                + " COUNT(*) FILTER (WHERE " + LATE + "),"
                + " COUNT(*) FILTER (WHERE o.status = 'POSTED' AND o.delivery_status = 'PART_RECEIVED')"
                + FROM + " WHERE " + where + " GROUP BY o.status"), params).getResultList();
        Map<PurchaseOrderStatus, Long> byStatus = new EnumMap<>(PurchaseOrderStatus.class);
        long all = 0;
        long awaiting = 0;
        long overdue = 0;
        long partReceived = 0;
        for (Object[] r : rows) {
            long n = ((Number) r[1]).longValue();
            byStatus.put(PurchaseOrderStatus.valueOf((String) r[0]), n);
            all += n;
            awaiting += ((Number) r[2]).longValue();
            overdue += ((Number) r[3]).longValue();
            partReceived += ((Number) r[4]).longValue();
        }
        Map<String, Long> counts = new LinkedHashMap<>();
        counts.put("ALL", all);
        for (PurchaseOrderStatus status : PurchaseOrderStatus.values()) {
            counts.put(status.name(), byStatus.getOrDefault(status, 0L));
        }
        counts.put(AWAITING_DELIVERY, awaiting);
        counts.put(OVERDUE, overdue);
        counts.put(PART_RECEIVED, partReceived);
        return counts;
    }

    private static Map<String, Long> emptyCounts() {
        Map<String, Long> counts = new LinkedHashMap<>();
        counts.put("ALL", 0L);
        for (PurchaseOrderStatus status : PurchaseOrderStatus.values()) {
            counts.put(status.name(), 0L);
        }
        counts.put(AWAITING_DELIVERY, 0L);
        counts.put(OVERDUE, 0L);
        counts.put(PART_RECEIVED, 0L);
        return counts;
    }

    private static Query bind(Query query, Map<String, Object> params) {
        params.forEach(query::setParameter);
        return query;
    }

    static LocalDate localDate(Object value) {
        if (value == null) {
            return null;
        }
        return value instanceof LocalDate d ? d : ((java.sql.Date) value).toLocalDate();
    }

    static Instant instant(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Instant i) {
            return i;
        }
        if (value instanceof OffsetDateTime o) {
            return o.toInstant();
        }
        return ((java.sql.Timestamp) value).toInstant();
    }
}
