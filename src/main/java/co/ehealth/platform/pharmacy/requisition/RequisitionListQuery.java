package co.ehealth.platform.pharmacy.requisition;

import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

// The Requisitions list: one page of rows, the status cards and the
// Ready-to-issue queue. The cards count with the same filters as the table
// (Tshwane's ignored them), and someone else's draft is never shown.
// Native SQL so the line totals are summed in the database; timestamps come
// back as epoch milliseconds and dates as ISO text, which every driver maps
// the same way.
@Repository
public class RequisitionListQuery {

    public static final int MAX_PAGE_SIZE = 100;

    private static final String LINE_TOTALS = ", (SELECT COUNT(*) FROM pharmacy_requisition_lines l WHERE l.requisition_id = r.id)"
            + ", (SELECT COALESCE(SUM(l.unit_cost * COALESCE(l.approved_quantity, l.requested_quantity)), 0)"
            + "   FROM pharmacy_requisition_lines l WHERE l.requisition_id = r.id)"
            + ", (SELECT COUNT(*) FROM pharmacy_requisition_lines l WHERE l.requisition_id = r.id"
            + "   AND l.approved_quantity > l.issued_quantity + l.closed_quantity)";
    private static final String PRIORITY_ORDER =
            "CASE r.priority WHEN 'EMERGENCY' THEN 0 WHEN 'URGENT' THEN 1 ELSE 2 END";

    private final EntityManager entityManager;

    public RequisitionListQuery(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    /** review: waiting for approval; issue: waiting to be issued; mine: raised by me; all. */
    public enum View { ALL, REVIEW, ISSUE, MINE }

    public record Filters(UUID facilityId, UUID demanderId, RequisitionStatus status, View view, LocalDate from,
                          LocalDate to, String q) {
    }

    public record Row(UUID id, String number, RequisitionStatus status, RequisitionPriority priority,
                      String requiredBy, Instant createdAt, Instant submittedAt, Instant decidedAt,
                      String requestedByName, UUID demanderId, String demanderName, String demanderCode,
                      String unitType, int items, BigDecimal value, int owedLines, boolean restClosed) {
    }

    public record Page(List<Row> items, long total, Map<String, Long> counts, List<Row> queue) {
    }

    @Transactional(readOnly = true)
    public Page list(Filters filters, UUID viewerId, int page, int size) {
        int safeSize = Math.max(1, Math.min(size, MAX_PAGE_SIZE));
        Where where = where(filters, viewerId, true);
        Query rows = entityManager.createNativeQuery(select() + where.sql
                + " ORDER BY r.created_at DESC, r.number DESC LIMIT :limit OFFSET :offset");
        where.bind(rows).setParameter("limit", safeSize).setParameter("offset", Math.max(0, page) * safeSize);
        List<Row> items = rows(rows);

        Where countWhere = where(filters, viewerId, false);
        Query counts = entityManager.createNativeQuery("SELECT r.status, COUNT(*) FROM pharmacy_requisitions r"
                + " JOIN pharmacy_demanders d ON d.id = r.demander_id" + countWhere.sql + " GROUP BY r.status");
        Map<String, Long> byStatus = new LinkedHashMap<>();
        for (RequisitionStatus status : RequisitionStatus.values()) {
            byStatus.put(status.name(), 0L);
        }
        @SuppressWarnings("unchecked")
        List<Object[]> countRows = countWhere.bind(counts).getResultList();
        countRows.forEach(r -> byStatus.put((String) r[0], ((Number) r[1]).longValue()));
        return new Page(items, count(where), byStatus, queue(filters.facilityId()));
    }

    // Approved and part-issued requisitions, Emergency first, then Urgent,
    // then the longest waiting since approval.
    @Transactional(readOnly = true)
    public List<Row> queue(UUID facilityId) {
        Query query = entityManager.createNativeQuery(select() + " WHERE r.status IN ('APPROVED', 'PART_ISSUED')"
                + (facilityId == null ? "" : " AND r.facility_id = :f")
                + " ORDER BY " + PRIORITY_ORDER + ", r.decided_at ASC LIMIT 12");
        if (facilityId != null) {
            query.setParameter("f", facilityId);
        }
        return rows(query);
    }

    private long count(Where where) {
        Query query = entityManager.createNativeQuery("SELECT COUNT(*) FROM pharmacy_requisitions r"
                + " JOIN pharmacy_demanders d ON d.id = r.demander_id" + where.sql);
        return ((Number) where.bind(query).getSingleResult()).longValue();
    }

    private static String select() {
        return "SELECT r.id, r.number, r.status, r.priority, CAST(r.required_by AS VARCHAR),"
                + " CAST(EXTRACT(EPOCH FROM r.created_at) * 1000 AS BIGINT),"
                + " CAST(EXTRACT(EPOCH FROM r.submitted_at) * 1000 AS BIGINT),"
                + " CAST(EXTRACT(EPOCH FROM r.decided_at) * 1000 AS BIGINT),"
                + " r.requested_by_name, d.id, d.name, d.code, d.unit_type" + LINE_TOTALS
                + ", r.close_reason IS NOT NULL"
                + " FROM pharmacy_requisitions r JOIN pharmacy_demanders d ON d.id = r.demander_id";
    }

    @SuppressWarnings("unchecked")
    private static List<Row> rows(Query query) {
        List<Row> rows = new ArrayList<>();
        for (Object[] r : (List<Object[]>) query.getResultList()) {
            rows.add(new Row((UUID) r[0], (String) r[1], RequisitionStatus.valueOf((String) r[2]),
                    RequisitionPriority.valueOf((String) r[3]), (String) r[4], instant(r[5]), instant(r[6]),
                    instant(r[7]), (String) r[8], (UUID) r[9], (String) r[10], (String) r[11], (String) r[12],
                    ((Number) r[13]).intValue(), (BigDecimal) r[14], ((Number) r[15]).intValue(), (Boolean) r[16]));
        }
        return rows;
    }

    // withStatus: the table filters by the chosen status and view; the cards
    // leave both out so every card keeps its own count.
    private static Where where(Filters f, UUID viewerId, boolean withStatus) {
        Where where = new Where();
        where.add("(r.status <> 'DRAFT' OR r.requested_by = :viewer)", "viewer", viewerId);
        if (f.facilityId() != null) {
            where.add("r.facility_id = :facility", "facility", f.facilityId());
        }
        if (f.demanderId() != null) {
            where.add("r.demander_id = :demander", "demander", f.demanderId());
        }
        if (f.from() != null) {
            where.add("r.created_at >= CAST(:fromDate AS DATE)", "fromDate", f.from().toString());
        }
        if (f.to() != null) {
            where.add("r.created_at < CAST(:toDate AS DATE) + 1", "toDate", f.to().toString());
        }
        if (f.q() != null && !f.q().isBlank()) {
            where.add("(LOWER(r.number) LIKE :q OR LOWER(d.name) LIKE :q OR LOWER(r.requested_by_name) LIKE :q"
                    + " OR EXISTS (SELECT 1 FROM pharmacy_requisition_lines l JOIN pharmacy_products p ON p.id = l.product_id"
                    + "   WHERE l.requisition_id = r.id AND (LOWER(p.display_name) LIKE :q OR LOWER(p.code) LIKE :q)))",
                    "q", "%" + f.q().trim().toLowerCase(Locale.ROOT) + "%");
        }
        if (f.view() == View.MINE) {
            where.add("r.requested_by = :mine", "mine", viewerId);
        }
        if (withStatus) {
            if (f.status() != null) {
                where.add("r.status = :status", "status", f.status().name());
            }
            if (f.view() == View.REVIEW) {
                where.add("r.status = 'SUBMITTED'", null, null);
            } else if (f.view() == View.ISSUE) {
                where.add("r.status IN ('APPROVED', 'PART_ISSUED')", null, null);
            }
        }
        return where;
    }

    private static Instant instant(Object epochMillis) {
        return epochMillis == null ? null : Instant.ofEpochMilli(((Number) epochMillis).longValue());
    }

    private static final class Where {
        private final StringBuilder clauses = new StringBuilder();
        private final Map<String, Object> params = new HashMap<>();
        String sql = "";

        void add(String clause, String name, Object value) {
            clauses.append(clauses.isEmpty() ? " WHERE " : " AND ").append(clause);
            if (name != null) {
                params.put(name, value);
            }
            sql = clauses.toString();
        }

        Query bind(Query query) {
            params.forEach(query::setParameter);
            return query;
        }
    }
}
