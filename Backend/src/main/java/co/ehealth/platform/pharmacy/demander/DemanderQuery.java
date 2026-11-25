package co.ehealth.platform.pharmacy.demander;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

// What the demander screens read: the list, the names behind a demander's
// ids, a clinic's stores and staff, the products a demander can be
// authorised for, and the suggested min / max for one of them.
@Service
public class DemanderQuery {

    private static final int SUGGESTION_DAYS = 30;

    @PersistenceContext
    private EntityManager entityManager;

    private final Clock clock;

    public DemanderQuery(Clock clock) {
        this.clock = clock;
    }

    public record Row(UUID id, String code, String name, String description, String unitType, UUID facilityId,
                      String clinicName, String contactName, String phone, String storeName, boolean dispensing,
                      long authorisedItems, boolean active) {
    }

    public record Option(UUID id, String name) {
    }

    public record StaffOption(UUID id, String name, String role) {
    }

    public record Names(String clinic, String store, String costCentre, String headName, String headRole) {
    }

    public record LinkableProduct(UUID id, String description, String icn, String ecn, String category,
                                  boolean active, boolean linked, Integer min, Integer max) {
    }

    public record Suggestion(BigDecimal avgDailyConsumption, Integer leadTimeDays, Integer reviewPeriodDays,
                             Integer suggestedMin, Integer suggestedMax) {
    }

    // Filters: one clinic (or all), active / inactive / all, and a search
    // over code, name, description and contact.
    @Transactional(readOnly = true)
    public List<Row> list(UUID clinicId, Boolean active, String search) {
        String q = search == null ? "" : search.trim().toLowerCase();
        @SuppressWarnings("unchecked")
        List<Object[]> rows = entityManager.createNativeQuery("SELECT d.id, d.code, d.name, d.description,"
                        + " d.unit_type, d.facility_id, f.name, d.contact_name, d.phone, l.name, d.dispensing,"
                        + " (SELECT COUNT(*) FROM pharmacy_demander_products dp WHERE dp.demander_id = d.id), d.active"
                        + " FROM pharmacy_demanders d JOIN facilities f ON f.id = d.facility_id"
                        + " JOIN pharmacy_stock_locations l ON l.id = d.store_location_id"
                        + " WHERE (CAST(:clinic AS uuid) IS NULL OR d.facility_id = CAST(:clinic AS uuid))"
                        + " AND (CAST(:active AS boolean) IS NULL OR d.active = CAST(:active AS boolean))"
                        + " AND (:q = '' OR LOWER(d.code) LIKE '%' || :q || '%' OR LOWER(d.name) LIKE '%' || :q || '%'"
                        + "      OR LOWER(COALESCE(d.description, '')) LIKE '%' || :q || '%'"
                        + "      OR LOWER(COALESCE(d.contact_name, '')) LIKE '%' || :q || '%')"
                        + " ORDER BY LOWER(f.name), LOWER(d.name) LIMIT 500")
                .setParameter("clinic", clinicId == null ? null : clinicId.toString())
                .setParameter("active", active == null ? null : active.toString())
                .setParameter("q", q).getResultList();
        List<Row> result = new ArrayList<>(rows.size());
        for (Object[] r : rows) {
            result.add(new Row((UUID) r[0], (String) r[1], (String) r[2], (String) r[3], (String) r[4], (UUID) r[5],
                    (String) r[6], (String) r[7], (String) r[8], (String) r[9], (Boolean) r[10],
                    ((Number) r[11]).longValue(), (Boolean) r[12]));
        }
        return result;
    }

    /** The clinic, store, cost centre and head of unit behind a demander's ids, in words. */
    @Transactional(readOnly = true)
    public Names names(DemanderDetails d) {
        Object[] r = (Object[]) entityManager.createNativeQuery("SELECT"
                        + " (SELECT name FROM facilities WHERE id = CAST(:f AS uuid)),"
                        + " (SELECT name FROM pharmacy_stock_locations WHERE id = CAST(:s AS uuid)),"
                        + " (SELECT account_number || ' — ' || name FROM pharmacy_cost_centres WHERE id = CAST(:c AS uuid)),"
                        + " (SELECT TRIM(first_name || ' ' || last_name) FROM users WHERE id = CAST(:h AS uuid)),"
                        + " (SELECT STRING_AGG(DISTINCT r.name, ', ') FROM user_roles ur JOIN roles r ON r.id = ur.role_id"
                        + "   WHERE ur.user_id = CAST(:h AS uuid))")
                .setParameter("f", text(d.facilityId())).setParameter("s", text(d.storeLocationId()))
                .setParameter("c", text(d.costCentreId())).setParameter("h", text(d.headUserId()))
                .getSingleResult();
        return new Names((String) r[0], (String) r[1], (String) r[2], (String) r[3], (String) r[4]);
    }

    @Transactional(readOnly = true)
    public String clinicName(UUID facilityId) {
        @SuppressWarnings("unchecked")
        List<String> names = entityManager.createNativeQuery("SELECT name FROM facilities WHERE id = :f")
                .setParameter("f", facilityId).getResultList();
        return names.isEmpty() ? null : names.get(0);
    }

    /** The clinic's active stores (stock locations). */
    @Transactional(readOnly = true)
    public List<Option> stores(UUID facilityId) {
        @SuppressWarnings("unchecked")
        List<Object[]> rows = entityManager.createNativeQuery("SELECT id, name FROM pharmacy_stock_locations"
                        + " WHERE facility_id = :f AND active AND kind = 'STORE' ORDER BY LOWER(name)")
                .setParameter("f", facilityId).getResultList();
        return rows.stream().map(r -> new Option((UUID) r[0], (String) r[1])).toList();
    }

    /** The clinic's active staff, with their roles, for "Head of unit". */
    @Transactional(readOnly = true)
    public List<StaffOption> staff(UUID facilityId) {
        @SuppressWarnings("unchecked")
        List<Object[]> rows = entityManager.createNativeQuery("SELECT u.id, TRIM(u.first_name || ' ' || u.last_name),"
                        + " (SELECT STRING_AGG(DISTINCT r.name, ', ') FROM user_roles ur JOIN roles r ON r.id = ur.role_id"
                        + "   WHERE ur.user_id = u.id)"
                        + " FROM users u WHERE u.status = 'ACTIVE' AND (u.facility_id = :f"
                        + "   OR EXISTS (SELECT 1 FROM user_facilities uf WHERE uf.user_id = u.id AND uf.facility_id = :f))"
                        + " ORDER BY LOWER(u.first_name), LOWER(u.last_name)")
                .setParameter("f", facilityId).getResultList();
        return rows.stream().map(r -> new StaffOption((UUID) r[0], (String) r[1], (String) r[2])).toList();
    }

    @Transactional(readOnly = true)
    public boolean storeBelongs(UUID storeId, UUID facilityId) {
        return stores(facilityId).stream().anyMatch(store -> store.id().equals(storeId));
    }

    @Transactional(readOnly = true)
    public boolean worksAt(UUID userId, UUID facilityId) {
        return staff(facilityId).stream().anyMatch(member -> member.id().equals(userId));
    }

    // Every active product (plus inactive ones still authorised), with
    // whether this demander may requisition it and its min / max.
    @Transactional(readOnly = true)
    public List<LinkableProduct> products(UUID demanderId) {
        @SuppressWarnings("unchecked")
        List<Object[]> rows = entityManager.createNativeQuery("SELECT p.id, p.display_name, p.code, c.ecn, cat.label,"
                        + " p.active, dp.product_id IS NOT NULL, dp.min_quantity, dp.max_quantity"
                        + " FROM pharmacy_products p"
                        + " LEFT JOIN pharmacy_demander_products dp ON dp.product_id = p.id AND dp.demander_id = :d"
                        + " LEFT JOIN pharmacy_product_catalogue c ON c.product_id = p.id"
                        + " LEFT JOIN pharmacy_catalogue_lookups cat ON cat.id = c.category_id"
                        + " WHERE p.active OR dp.product_id IS NOT NULL"
                        + " ORDER BY LOWER(p.display_name), p.id")
                .setParameter("d", demanderId).getResultList();
        List<LinkableProduct> products = new ArrayList<>(rows.size());
        for (Object[] r : rows) {
            products.add(new LinkableProduct((UUID) r[0], (String) r[1], (String) r[2], (String) r[3], (String) r[4],
                    (Boolean) r[5], (Boolean) r[6], integer(r[7]), integer(r[8])));
        }
        return products;
    }

    // Tshwane's "Calculate stock levels": average daily consumption is what
    // the clinic dispensed of the product over the last 30 days / 30;
    // suggested min = that x the lead time, suggested max = that x the
    // review period, both from the product's settings at the clinic.
    @Transactional(readOnly = true)
    public Suggestion suggestion(UUID facilityId, UUID productId) {
        Instant since = clock.instant().minus(SUGGESTION_DAYS, ChronoUnit.DAYS);
        Object[] r = (Object[]) entityManager.createNativeQuery("SELECT"
                        + " (SELECT COALESCE(SUM(-e.quantity_delta), 0) FROM pharmacy_stock_entries e"
                        + "   JOIN pharmacy_stock_transactions t ON t.id = e.transaction_id"
                        + "   JOIN pharmacy_stock_accounts a ON a.id = e.stock_account_id"
                        + "   WHERE t.type = 'DISPENSE' AND t.facility_id = :f AND a.product_id = :p"
                        + "   AND e.quantity_delta < 0 AND t.created_at >= :since),"
                        + " (SELECT lead_time_days FROM pharmacy_facility_stock_profiles WHERE facility_id = :f AND product_id = :p),"
                        + " (SELECT review_period_days FROM pharmacy_facility_stock_profiles WHERE facility_id = :f AND product_id = :p)")
                .setParameter("f", facilityId).setParameter("p", productId).setParameter("since", since)
                .getSingleResult();
        BigDecimal adc = new BigDecimal(((Number) r[0]).longValue())
                .divide(BigDecimal.valueOf(SUGGESTION_DAYS), 2, RoundingMode.HALF_UP);
        Integer lead = integer(r[1]);
        Integer review = integer(r[2]);
        return new Suggestion(adc, lead, review, times(adc, lead), times(adc, review));
    }

    private static Integer times(BigDecimal adc, Integer days) {
        return days == null ? null : adc.multiply(BigDecimal.valueOf(days)).setScale(0, RoundingMode.CEILING).intValue();
    }

    private static Integer integer(Object value) {
        return value == null ? null : ((Number) value).intValue();
    }

    private static String text(UUID id) {
        return id == null ? null : id.toString();
    }
}
