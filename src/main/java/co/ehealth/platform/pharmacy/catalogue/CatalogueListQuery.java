package co.ehealth.platform.pharmacy.catalogue;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

// The catalogue list as one clinic sees it: every product (with or without
// catalogue details), its classification in words, that clinic's bin and
// levels, and what it has on hand. One query per page rather than a lookup
// per row; filters are only added to the SQL when they are set, so
// PostgreSQL never has to guess the type of a null parameter.
@Repository
public class CatalogueListQuery {

    public static final int MAX_PAGE_SIZE = 200;
    // Tshwane's "Expiring" counter looks 30 days ahead.
    private static final int EXPIRY_HORIZON_DAYS = 30;

    // Usable stock at the clinic per product: the AVAILABLE bucket of the
    // clinic's stores, as the stock screens count it (ward stock excluded).
    private static final String BALANCES = "WITH bal AS (SELECT a.product_id, SUM(a.quantity) AS on_hand,"
            + " MIN(b.expiry_date) FILTER (WHERE a.quantity > 0) AS next_expiry,"
            + " BOOL_OR(a.quantity > 0 AND b.expiry_date <= :soon) AS expiring"
            + " FROM pharmacy_stock_accounts a"
            + " JOIN pharmacy_stock_locations l ON l.id = a.location_id AND l.facility_id = :facilityId"
            + " AND l.kind = 'STORE'"
            + " LEFT JOIN pharmacy_batches b ON b.id = a.batch_id"
            + " WHERE a.bucket = 'AVAILABLE' GROUP BY a.product_id) ";

    private static final String READY = "COALESCE(c.generic_name_id IS NOT NULL AND c.strength_id IS NOT NULL"
            + " AND c.dosage_form_id IS NOT NULL AND c.pack_size IS NOT NULL AND c.route_id IS NOT NULL, FALSE)";
    private static final String STOCKED = "COALESCE(fp.active, FALSE)";
    private static final String ON_HAND = "COALESCE(bal.on_hand, 0)";
    // Stock value at the catalogue's unit cost (ProductUnitCosts' own why-note).
    private static final String VALUE = ProductUnitCosts.costOfSql(ON_HAND);

    private static final String FROM = " FROM pharmacy_products p"
            + " LEFT JOIN pharmacy_product_catalogue c ON c.product_id = p.id"
            + " LEFT JOIN pharmacy_facility_products fp ON fp.product_id = p.id AND fp.facility_id = :facilityId"
            + " LEFT JOIN pharmacy_facility_stock_profiles sp ON sp.product_id = p.id"
            + " AND sp.facility_id = :facilityId"
            + " LEFT JOIN bal ON bal.product_id = p.id";

    private static final String LABELS = " LEFT JOIN pharmacy_catalogue_lookups cat ON cat.id = c.category_id"
            + " LEFT JOIN pharmacy_catalogue_lookups g1 ON g1.id = c.group1_id"
            + " LEFT JOIN pharmacy_catalogue_lookups g2 ON g2.id = c.group2_id"
            + " LEFT JOIN pharmacy_catalogue_lookups con ON con.id = c.contract_id"
            + " LEFT JOIN pharmacy_catalogue_lookups bin ON bin.id = sp.bin_location_id";

    // ven is VARCHAR(1), which the driver would hand back as a Character.
    private static final String COLUMNS = "SELECT p.id, p.code, p.display_name, p.active, c.atc_code, c.nsn, c.ecn,"
            + " c.order_type, CAST(c.ven AS TEXT) AS ven, cat.label AS category, g1.label AS group1,"
            + " g2.label AS group2, con.label AS contract, c.moq, c.pack_cost, c.schedule, bin.label AS bin,"
            + " fp.reorder_threshold, fp.target_quantity, sp.safety_stock, " + STOCKED + " AS stocked, "
            + READY + " AS ready, " + ON_HAND + " AS on_hand, CAST(bal.next_expiry AS TEXT) AS next_expiry";

    @PersistenceContext
    private EntityManager entityManager;

    private final Clock clock;
    private final ObjectMapper objectMapper;

    public CatalogueListQuery(Clock clock, ObjectMapper objectMapper) {
        this.clock = clock;
        this.objectMapper = objectMapper;
    }

    // Tshwane's stock filter: under the minimum (short stock), over the
    // maximum (overstock), with or without stock, or expiring soon.
    public enum StockLevel { BELOW_MIN, ABOVE_MAX, IN_STOCK, OUT_OF_STOCK, EXPIRING }

    public record Filter(UUID facilityId, String search, Boolean active, UUID categoryId, UUID group1Id,
                         UUID group2Id, UUID contractId, UUID binLocationId, OrderType orderType, VenClass ven,
                         Boolean stocked, Boolean dispensingReady, StockLevel stock) {
    }

    public record Row(UUID id, String icn, String description, boolean active, String atcCode, String nsn,
                      String ecn, String orderType, String ven, String category, String group1, String group2,
                      String contract, Integer moq, BigDecimal packCost, Integer schedule, String binLocation,
                      Integer minimum, Integer maximum, Integer safetyStock, boolean stocked,
                      boolean dispensingReady, long onHand, String nextExpiry) {
    }

    // Counts for the whole catalogue at this clinic, whatever the filters:
    // ours (total, active, stocked, not ready) and Tshwane's (below minimum,
    // in stock, expiring within 30 days, stock value).
    public record Summary(long total, long active, long stockedHere, long incomplete, long belowMinimum,
                          long inStock, long expiringSoon, BigDecimal stockValue) {
    }

    public record Result(List<Row> items, int page, int size, long totalItems, boolean hasMore, Summary summary) {
    }

    // One entry of a product's change log. facilityName is the clinic the
    // change was made for, when it was made for one.
    public record Change(UUID id, String action, Instant at, String byName, String facilityName,
                         Map<String, Object> before, Map<String, Object> after) {
    }

    @Transactional(readOnly = true)
    public Result find(Filter filter, int page, int size) {
        int boundedSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        int boundedPage = Math.max(page, 0);
        Map<String, Object> params = baseParams(filter.facilityId());
        String where = where(filter, params);

        Query rowsQuery = entityManager.createNativeQuery(
                BALANCES + COLUMNS + FROM + LABELS + where + " ORDER BY LOWER(p.display_name), p.id");
        params.forEach(rowsQuery::setParameter);
        rowsQuery.setFirstResult(boundedPage * boundedSize);
        rowsQuery.setMaxResults(boundedSize);
        @SuppressWarnings("unchecked")
        List<Object[]> raw = rowsQuery.getResultList();
        List<Row> rows = new ArrayList<>(raw.size());
        for (Object[] r : raw) {
            rows.add(new Row((UUID) r[0], (String) r[1], (String) r[2], (Boolean) r[3], (String) r[4],
                    (String) r[5], (String) r[6], (String) r[7], (String) r[8], (String) r[9], (String) r[10],
                    (String) r[11], (String) r[12], integer(r[13]), (BigDecimal) r[14], integer(r[15]),
                    (String) r[16], integer(r[17]), integer(r[18]), integer(r[19]), (Boolean) r[20],
                    (Boolean) r[21], ((Number) r[22]).longValue(), (String) r[23]));
        }

        Query countQuery = entityManager.createNativeQuery(BALANCES + "SELECT COUNT(*)" + FROM + where);
        params.forEach(countQuery::setParameter);
        long total = ((Number) countQuery.getSingleResult()).longValue();
        return new Result(rows, boundedPage, boundedSize, total, (long) (boundedPage + 1) * boundedSize < total,
                summary(filter.facilityId()));
    }

    // What one clinic has on hand of one product, in its stock unit.
    @Transactional(readOnly = true)
    public long onHand(UUID productId, UUID facilityId) {
        Query query = entityManager.createNativeQuery(BALANCES + "SELECT COALESCE(SUM(on_hand), 0) FROM bal"
                + " WHERE product_id = :productId");
        baseParams(facilityId).forEach(query::setParameter);
        query.setParameter("productId", productId);
        return ((Number) query.getSingleResult()).longValue();
    }

    // ATC codes already on file, for the editor's suggestions.
    @Transactional(readOnly = true)
    public List<String> atcCodes() {
        @SuppressWarnings("unchecked")
        List<String> codes = entityManager.createNativeQuery("SELECT DISTINCT atc_code"
                + " FROM pharmacy_product_catalogue WHERE atc_code IS NOT NULL ORDER BY atc_code").getResultList();
        return codes;
    }

    // The product's change log (Tshwane's Change Log tab), newest first, from
    // the audit trail: everything recorded against the product. An entry
    // whose before and after are the same records a save that changed
    // nothing (written before such saves stopped being recorded), so the
    // log leaves it out; the organization's audit trail still has it.
    @Transactional(readOnly = true)
    public List<Change> changes(UUID productId) {
        @SuppressWarnings("unchecked")
        List<Object[]> raw = entityManager.createNativeQuery("SELECT a.id, a.action, a.created_at,"
                        + " NULLIF(TRIM(CONCAT(u.first_name, ' ', u.last_name)), ''), f.name,"
                        + " CAST(a.before_value AS TEXT), CAST(a.after_value AS TEXT)"
                        + " FROM audit_log a LEFT JOIN users u ON u.id = a.user_id"
                        + " LEFT JOIN facilities f ON f.id = a.facility_id"
                        + " WHERE a.entity_type = 'PharmacyProduct' AND a.entity_id = :id"
                        + " AND (a.before_value IS NULL OR a.before_value IS DISTINCT FROM a.after_value)"
                        + " ORDER BY a.created_at DESC LIMIT 200")
                .setParameter("id", productId.toString()).getResultList();
        List<Change> changes = new ArrayList<>(raw.size());
        for (Object[] r : raw) {
            changes.add(new Change((UUID) r[0], (String) r[1], instant(r[2]), (String) r[3], (String) r[4],
                    json((String) r[5]), json((String) r[6])));
        }
        return changes;
    }

    private Summary summary(UUID facilityId) {
        Query query = entityManager.createNativeQuery(BALANCES + "SELECT COUNT(*),"
                + " COUNT(*) FILTER (WHERE p.active),"
                + " COUNT(*) FILTER (WHERE p.active AND " + STOCKED + "),"
                + " COUNT(*) FILTER (WHERE p.active AND NOT " + READY + "),"
                + " COUNT(*) FILTER (WHERE p.active AND " + STOCKED + " AND fp.reorder_threshold IS NOT NULL"
                + " AND " + ON_HAND + " < fp.reorder_threshold),"
                + " COUNT(*) FILTER (WHERE " + ON_HAND + " > 0),"
                + " COUNT(*) FILTER (WHERE COALESCE(bal.expiring, FALSE)),"
                + " COALESCE(SUM(" + VALUE + "), 0)" + FROM);
        baseParams(facilityId).forEach(query::setParameter);
        Object[] r = (Object[]) query.getSingleResult();
        return new Summary(count(r[0]), count(r[1]), count(r[2]), count(r[3]), count(r[4]), count(r[5]),
                count(r[6]), ((BigDecimal) r[7]).setScale(2, java.math.RoundingMode.HALF_UP));
    }

    private Map<String, Object> baseParams(UUID facilityId) {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("facilityId", facilityId);
        params.put("soon", LocalDate.now(clock).plusDays(EXPIRY_HORIZON_DAYS));
        return params;
    }

    private static String where(Filter f, Map<String, Object> params) {
        List<String> clauses = new ArrayList<>();
        if (f.search() != null && !f.search().isBlank()) {
            clauses.add("(p.display_name ILIKE :q OR p.code ILIKE :q OR p.barcode ILIKE :q OR c.nsn ILIKE :q"
                    + " OR c.ecn ILIKE :q OR c.atc_code ILIKE :q)");
            params.put("q", "%" + f.search().trim().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
                    + "%");
        }
        if (f.active() != null) {
            clauses.add(f.active() ? "p.active" : "NOT p.active");
        }
        equal(clauses, params, "c.category_id", "categoryId", f.categoryId());
        equal(clauses, params, "c.group1_id", "group1Id", f.group1Id());
        equal(clauses, params, "c.group2_id", "group2Id", f.group2Id());
        equal(clauses, params, "c.contract_id", "contractId", f.contractId());
        equal(clauses, params, "sp.bin_location_id", "binLocationId", f.binLocationId());
        equal(clauses, params, "c.order_type", "orderType", f.orderType() == null ? null : f.orderType().name());
        equal(clauses, params, "c.ven", "ven", f.ven() == null ? null : f.ven().name());
        if (f.stocked() != null) {
            clauses.add(f.stocked() ? STOCKED : "NOT " + STOCKED);
        }
        if (f.dispensingReady() != null) {
            clauses.add(f.dispensingReady() ? READY : "NOT " + READY);
        }
        if (f.stock() != null) {
            clauses.add(switch (f.stock()) {
                case BELOW_MIN -> STOCKED + " AND fp.reorder_threshold IS NOT NULL AND " + ON_HAND
                        + " < fp.reorder_threshold";
                case ABOVE_MAX -> "fp.target_quantity IS NOT NULL AND " + ON_HAND + " > fp.target_quantity";
                case IN_STOCK -> ON_HAND + " > 0";
                case OUT_OF_STOCK -> STOCKED + " AND " + ON_HAND + " <= 0";
                case EXPIRING -> "COALESCE(bal.expiring, FALSE)";
            });
        }
        return clauses.isEmpty() ? "" : " WHERE " + String.join(" AND ", clauses);
    }

    private static void equal(List<String> clauses, Map<String, Object> params, String column, String name,
                              Object value) {
        if (value != null) {
            clauses.add(column + " = :" + name);
            params.put(name, value);
        }
    }

    private Map<String, Object> json(String text) {
        if (text == null) {
            return null;
        }
        try {
            return objectMapper.readValue(text, new TypeReference<Map<String, Object>>() { });
        } catch (Exception ex) {
            return Map.of("details", text);
        }
    }

    private static Instant instant(Object value) {
        if (value instanceof Instant instant) {
            return instant;
        }
        if (value instanceof java.time.OffsetDateTime offset) {
            return offset.toInstant();
        }
        return value instanceof java.sql.Timestamp timestamp ? timestamp.toInstant() : null;
    }

    private static long count(Object value) {
        return ((Number) value).longValue();
    }

    private static Integer integer(Object value) {
        return value == null ? null : ((Number) value).intValue();
    }
}
