package co.ehealth.platform.reference;

import co.ehealth.platform.core.audit.AuditDetails;
import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.diagnosis.Diagnosis;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

// System Settings -> ICD-10: Add Conditions (the groups diagnoses are filed
// under), the diagnoses, and Link Medicine (the Product Catalogue products a
// diagnosis is treated with), plus the review list of Standard Treatment
// Guideline lines that didn't match a catalogue product. The admin endpoints
// are under /api/v1/admin/** (organisation admins only); every change is
// audited.
@Service
public class ReferenceDataService {

    static final int MAX_PAGE_SIZE = 100;

    private final EntityManager em;
    private final AuditLogService audit;
    private final Clock clock;

    public ReferenceDataService(EntityManager em, AuditLogService audit, Clock clock) {
        this.em = em;
        this.audit = audit;
        this.clock = clock;
    }

    public record PageOf<T>(List<T> items, int page, int size, long totalItems, boolean hasMore) {
        static <T> PageOf<T> of(List<T> items, int page, int size, long total) {
            return new PageOf<>(items, page, size, total, (long) (page + 1) * size < total);
        }
    }

    static int size(Integer size) {
        return size == null || size < 1 ? 25 : Math.min(size, MAX_PAGE_SIZE);
    }

    static int page(Integer page) {
        return page == null || page < 0 ? 0 : page;
    }

    static String like(String q) {
        String text = q == null ? "" : q.trim().toLowerCase(Locale.ROOT).replaceAll("[%_\\\\]", "");
        return "%" + text.replaceAll("\\s+", " ") + "%";
    }

    static String clean(String text, int max, String label) {
        String value = text == null ? "" : text.trim().replaceAll("\\s+", " ");
        if (value.isEmpty()) {
            throw new ReferenceDataException("Enter the " + label + ".");
        }
        if (value.length() > max) {
            throw new ReferenceDataException("The " + label + " can be at most " + max + " characters.");
        }
        return value;
    }

    @SuppressWarnings("unchecked")
    private List<Object[]> rows(Query q) {
        return q.getResultList();
    }

    private static UUID uuid(Object o) {
        return o == null ? null : (UUID) o;
    }

    private static Instant instant(Object o) {
        if (o == null) {
            return null;
        }
        return o instanceof Timestamp t ? t.toInstant() : o instanceof Instant i ? i : ((java.time.OffsetDateTime) o).toInstant();
    }

    private static long count(Object o) {
        return ((Number) o).longValue();
    }

    // ------------------------------------------------------------ conditions

    public record ConditionView(UUID id, String name, boolean active, long diagnoses) {
    }

    @Transactional(readOnly = true)
    public PageOf<ConditionView> conditions(String q, Integer pageNo, Integer sizeNo) {
        int page = page(pageNo), size = size(sizeNo);
        String where = " FROM diagnosis_condition_groups g WHERE g.name_key LIKE :q";
        long total = count(em.createNativeQuery("SELECT count(*)" + where).setParameter("q", like(q)).getSingleResult());
        List<ConditionView> items = rows(em.createNativeQuery("SELECT g.id, g.name, g.active,"
                        + " (SELECT count(*) FROM diagnoses d WHERE d.condition_group_id = g.id)" + where
                        + " ORDER BY g.name_key LIMIT :size OFFSET :offset")
                .setParameter("q", like(q)).setParameter("size", size).setParameter("offset", page * size))
                .stream().map(r -> new ConditionView(uuid(r[0]), (String) r[1], (Boolean) r[2], count(r[3]))).toList();
        return PageOf.of(items, page, size, total);
    }

    @Transactional
    public ConditionView createCondition(String name, UUID userId) {
        String value = clean(name, 150, "condition name");
        String key = Diagnosis.keyOf(value);
        if (count(em.createNativeQuery("SELECT count(*) FROM diagnosis_condition_groups WHERE name_key = :k")
                .setParameter("k", key).getSingleResult()) > 0) {
            throw new ReferenceDataException("The condition \"" + value + "\" already exists.");
        }
        UUID id = UUID.randomUUID();
        em.createNativeQuery("INSERT INTO diagnosis_condition_groups (id, name, name_key, created_by, created_at, updated_at)"
                        + " VALUES (:id, :n, :k, :u, :t, :t)")
                .setParameter("id", id).setParameter("n", value).setParameter("k", key).setParameter("u", userId)
                .setParameter("t", Timestamp.from(clock.instant())).executeUpdate();
        audit.append(userId, null, "CONDITION_GROUP_CREATED", "DiagnosisConditionGroup", id.toString(), null,
                AuditDetails.of("name", value));
        return new ConditionView(id, value, true, 0);
    }

    @Transactional
    public ConditionView updateCondition(UUID id, String name, Boolean active, UUID userId) {
        List<Object[]> found = rows(em.createNativeQuery("SELECT name, active FROM diagnosis_condition_groups WHERE id = :id")
                .setParameter("id", id));
        if (found.isEmpty()) {
            throw new ReferenceDataException("That condition doesn't exist.");
        }
        String value = name == null ? (String) found.get(0)[0] : clean(name, 150, "condition name");
        boolean on = active == null ? (Boolean) found.get(0)[1] : active;
        String key = Diagnosis.keyOf(value);
        if (count(em.createNativeQuery("SELECT count(*) FROM diagnosis_condition_groups WHERE name_key = :k AND id <> :id")
                .setParameter("k", key).setParameter("id", id).getSingleResult()) > 0) {
            throw new ReferenceDataException("The condition \"" + value + "\" already exists.");
        }
        em.createNativeQuery("UPDATE diagnosis_condition_groups SET name = :n, name_key = :k, active = :a, updated_at = :t WHERE id = :id")
                .setParameter("n", value).setParameter("k", key).setParameter("a", on)
                .setParameter("t", Timestamp.from(clock.instant())).setParameter("id", id).executeUpdate();
        audit.append(userId, null, "CONDITION_GROUP_UPDATED", "DiagnosisConditionGroup", id.toString(),
                AuditDetails.of("name", found.get(0)[0], "active", found.get(0)[1]), AuditDetails.of("name", value, "active", on));
        long diagnoses = count(em.createNativeQuery("SELECT count(*) FROM diagnoses WHERE condition_group_id = :id")
                .setParameter("id", id).getSingleResult());
        return new ConditionView(id, value, on, diagnoses);
    }

    // ------------------------------------------------------------- diagnoses

    // medicines: products linked; toReview: guideline lines for it still needing a decision.
    public record DiagnosisView(UUID id, String code, String name, String source, boolean active, UUID conditionId,
                                String conditionName, long medicines, long toReview) {
    }

    private static final String DIAGNOSIS_COLUMNS = "SELECT d.id, d.code, d.name, d.source, d.active, g.id, g.name,"
            + " (SELECT count(*) FROM diagnosis_products dp WHERE dp.diagnosis_id = d.id),"
            + " (SELECT count(*) FROM stg_medicine_lines l WHERE l.diagnosis_id = d.id AND l.status IN ('SUGGESTED','UNMATCHED'))";
    private static final String DIAGNOSIS_FROM = " FROM diagnoses d LEFT JOIN diagnosis_condition_groups g ON g.id = d.condition_group_id";

    private static DiagnosisView diagnosis(Object[] r) {
        return new DiagnosisView(uuid(r[0]), (String) r[1], (String) r[2], (String) r[3], (Boolean) r[4], uuid(r[5]),
                (String) r[6], count(r[7]), count(r[8]));
    }

    // filter: ALL, LINKED (has medicines), NO_MEDICINES, TO_REVIEW.
    @Transactional(readOnly = true)
    public PageOf<DiagnosisView> diagnoses(String q, UUID conditionId, String filter, Integer pageNo, Integer sizeNo) {
        int page = page(pageNo), size = size(sizeNo);
        StringBuilder where = new StringBuilder(" WHERE (d.name_key LIKE :q OR lower(coalesce(d.code, '')) LIKE :q)");
        if (conditionId != null) {
            where.append(" AND d.condition_group_id = :c");
        }
        switch (filter == null ? "ALL" : filter) {
            case "LINKED" -> where.append(" AND EXISTS (SELECT 1 FROM diagnosis_products dp WHERE dp.diagnosis_id = d.id)");
            case "NO_MEDICINES" -> where.append(" AND NOT EXISTS (SELECT 1 FROM diagnosis_products dp WHERE dp.diagnosis_id = d.id)");
            case "TO_REVIEW" -> where.append(" AND EXISTS (SELECT 1 FROM stg_medicine_lines l WHERE l.diagnosis_id = d.id"
                    + " AND l.status IN ('SUGGESTED','UNMATCHED'))");
            default -> { }
        }
        Query countQ = em.createNativeQuery("SELECT count(*)" + DIAGNOSIS_FROM + where).setParameter("q", like(q));
        Query listQ = em.createNativeQuery(DIAGNOSIS_COLUMNS + DIAGNOSIS_FROM + where
                        + " ORDER BY coalesce(g.name_key, 'zzz'), d.name_key LIMIT :size OFFSET :offset")
                .setParameter("q", like(q)).setParameter("size", size).setParameter("offset", page * size);
        if (conditionId != null) {
            countQ.setParameter("c", conditionId);
            listQ.setParameter("c", conditionId);
        }
        return PageOf.of(rows(listQ).stream().map(ReferenceDataService::diagnosis).toList(), page, size,
                count(countQ.getSingleResult()));
    }

    private DiagnosisView diagnosis(UUID id) {
        List<Object[]> found = rows(em.createNativeQuery(DIAGNOSIS_COLUMNS + DIAGNOSIS_FROM + " WHERE d.id = :id")
                .setParameter("id", id));
        if (found.isEmpty()) {
            throw new ReferenceDataException("That diagnosis doesn't exist.");
        }
        return diagnosis(found.get(0));
    }

    private void requireCondition(UUID conditionId) {
        if (conditionId != null && count(em.createNativeQuery("SELECT count(*) FROM diagnosis_condition_groups WHERE id = :id")
                .setParameter("id", conditionId).getSingleResult()) == 0) {
            throw new ReferenceDataException("Choose a condition from the list.");
        }
    }

    private static String icdCode(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        String value = code.trim().toUpperCase(Locale.ROOT);
        if (!value.matches("[A-Z][0-9]{2}(\\.[0-9A-Z]{1,4})?")) {
            throw new ReferenceDataException("An ICD-10 code looks like J03 or J03.9.");
        }
        return value;
    }

    @Transactional
    public DiagnosisView createDiagnosis(UUID conditionId, String name, String code, UUID userId) {
        requireCondition(conditionId);
        String value = clean(name, Diagnosis.MAX_NAME_LENGTH, "diagnosis");
        String key = Diagnosis.keyOf(value);
        if (count(em.createNativeQuery("SELECT count(*) FROM diagnoses WHERE name_key = :k").setParameter("k", key)
                .getSingleResult()) > 0) {
            throw new ReferenceDataException("The diagnosis \"" + value + "\" already exists. Search for it to link its medicines.");
        }
        String icd = icdCode(code);
        UUID id = UUID.randomUUID();
        em.createNativeQuery("INSERT INTO diagnoses (id, code, name, name_key, source, catalogue_version, active, created_by,"
                        + " created_at, condition_group_id) VALUES (:id, :code, :n, :k, :s, :v, TRUE, :u, :t, :c)")
                .setParameter("id", id).setParameter("code", icd).setParameter("n", value).setParameter("k", key)
                .setParameter("s", icd == null ? "CUSTOM" : "ICD10").setParameter("v", icd == null ? null : "ICD-10 WHO")
                .setParameter("u", userId).setParameter("t", Timestamp.from(clock.instant())).setParameter("c", conditionId)
                .executeUpdate();
        audit.append(userId, null, "DIAGNOSIS_CREATED", "Diagnosis", id.toString(), null,
                AuditDetails.of("name", value, "code", icd, "condition", conditionId));
        return diagnosis(id);
    }

    @Transactional
    public DiagnosisView updateDiagnosis(UUID id, UUID conditionId, String name, String code, Boolean active, UUID userId) {
        DiagnosisView before = diagnosis(id);
        requireCondition(conditionId);
        String value = name == null ? before.name() : clean(name, Diagnosis.MAX_NAME_LENGTH, "diagnosis");
        String key = Diagnosis.keyOf(value);
        if (count(em.createNativeQuery("SELECT count(*) FROM diagnoses WHERE name_key = :k AND id <> :id")
                .setParameter("k", key).setParameter("id", id).getSingleResult()) > 0) {
            throw new ReferenceDataException("The diagnosis \"" + value + "\" already exists.");
        }
        String icd = code == null ? before.code() : icdCode(code);
        boolean on = active == null ? before.active() : active;
        em.createNativeQuery("UPDATE diagnoses SET name = :n, name_key = :k, code = :code, active = :a, condition_group_id = :c,"
                        + " updated_at = :t WHERE id = :id")
                .setParameter("n", value).setParameter("k", key).setParameter("code", icd).setParameter("a", on)
                .setParameter("c", conditionId).setParameter("t", Timestamp.from(clock.instant())).setParameter("id", id)
                .executeUpdate();
        audit.append(userId, null, "DIAGNOSIS_UPDATED", "Diagnosis", id.toString(),
                AuditDetails.of("name", before.name(), "code", before.code(), "condition", before.conditionId(), "active", before.active()),
                AuditDetails.of("name", value, "code", icd, "condition", conditionId, "active", on));
        return diagnosis(id);
    }

    // ----------------------------------------------------- linked medicines

    public record ProductView(UUID id, String code, String name, String atcCode, boolean active) {
    }

    public record LinkView(ProductView product, String source, Instant linkedAt) {
    }

    // A guideline line for the diagnosis that still needs a decision, with the
    // close catalogue product found for it (if any).
    public record GuidelineLineView(UUID id, String diagnosisName, UUID diagnosisId, String conditionText, String atcCode,
                                    String medicationText, String status, ProductView suggested, ProductView linked) {
    }

    public record DiagnosisMedicines(DiagnosisView diagnosis, List<LinkView> links, List<GuidelineLineView> toReview) {
    }

    private static final String PRODUCT_COLUMNS = "p.id, p.code, p.display_name, c.atc_code, p.active";

    private static ProductView product(Object[] r, int at) {
        return r[at] == null ? null : new ProductView(uuid(r[at]), (String) r[at + 1], (String) r[at + 2], (String) r[at + 3],
                (Boolean) r[at + 4]);
    }

    @Transactional(readOnly = true)
    public DiagnosisMedicines medicines(UUID diagnosisId) {
        DiagnosisView d = diagnosis(diagnosisId);
        List<LinkView> links = rows(em.createNativeQuery("SELECT " + PRODUCT_COLUMNS + ", dp.source, dp.created_at"
                        + " FROM diagnosis_products dp JOIN pharmacy_products p ON p.id = dp.product_id"
                        + " LEFT JOIN pharmacy_product_catalogue c ON c.product_id = p.id"
                        + " WHERE dp.diagnosis_id = :d ORDER BY p.display_name").setParameter("d", diagnosisId))
                .stream().map(r -> new LinkView(product(r, 0), (String) r[5], instant(r[6]))).toList();
        List<GuidelineLineView> review = guidelineLines(" WHERE l.diagnosis_id = :d AND l.status IN ('SUGGESTED','UNMATCHED')",
                Map.of("d", diagnosisId), 0, 500).items();
        return new DiagnosisMedicines(d, links, review);
    }

    // Only Product Catalogue products can be linked.
    private ProductView catalogueProduct(UUID productId) {
        List<Object[]> found = rows(em.createNativeQuery("SELECT " + PRODUCT_COLUMNS + " FROM pharmacy_products p"
                + " JOIN pharmacy_product_catalogue c ON c.product_id = p.id WHERE p.id = :id").setParameter("id", productId));
        if (found.isEmpty()) {
            throw new ReferenceDataException("Only Product Catalogue products can be linked. Add the product to the catalogue first.");
        }
        ProductView p = product(found.get(0), 0);
        if (!p.active()) {
            throw new ReferenceDataException(p.name() + " is switched off in the Product Catalogue.");
        }
        return p;
    }

    @Transactional
    public DiagnosisMedicines link(UUID diagnosisId, UUID productId, UUID userId) {
        DiagnosisView d = diagnosis(diagnosisId);
        ProductView p = catalogueProduct(productId);
        int added = em.createNativeQuery("INSERT INTO diagnosis_products (diagnosis_id, product_id, source, created_by, created_at)"
                        + " VALUES (:d, :p, 'MANUAL', :u, :t) ON CONFLICT (diagnosis_id, product_id) DO NOTHING")
                .setParameter("d", diagnosisId).setParameter("p", productId).setParameter("u", userId)
                .setParameter("t", Timestamp.from(clock.instant())).executeUpdate();
        if (added > 0) {
            audit.append(userId, null, "DIAGNOSIS_MEDICINE_LINKED", "Diagnosis", diagnosisId.toString(), null,
                    AuditDetails.of("diagnosis", d.name(), "product", p.code(), "productName", p.name()));
        }
        return medicines(diagnosisId);
    }

    @Transactional
    public DiagnosisMedicines unlink(UUID diagnosisId, UUID productId, UUID userId) {
        DiagnosisView d = diagnosis(diagnosisId);
        int removed = em.createNativeQuery("DELETE FROM diagnosis_products WHERE diagnosis_id = :d AND product_id = :p")
                .setParameter("d", diagnosisId).setParameter("p", productId).executeUpdate();
        if (removed > 0) {
            // A guideline line pointing at it goes back to the review list.
            em.createNativeQuery("UPDATE stg_medicine_lines SET status = 'SUGGESTED', suggested_product_id = product_id,"
                            + " product_id = NULL, resolved_by = :u, resolved_at = :t WHERE diagnosis_id = :d AND product_id = :p")
                    .setParameter("u", userId).setParameter("t", Timestamp.from(clock.instant()))
                    .setParameter("d", diagnosisId).setParameter("p", productId).executeUpdate();
            audit.append(userId, null, "DIAGNOSIS_MEDICINE_UNLINKED", "Diagnosis", diagnosisId.toString(),
                    AuditDetails.of("diagnosis", d.name(), "product", productId.toString()), null);
        }
        return medicines(diagnosisId);
    }

    // Product Catalogue products, to pick one to link.
    @Transactional(readOnly = true)
    public List<ProductView> searchProducts(String q) {
        String text = q == null ? "" : q.trim();
        if (text.length() < 2) {
            return List.of();
        }
        return rows(em.createNativeQuery("SELECT " + PRODUCT_COLUMNS + " FROM pharmacy_products p"
                        + " JOIN pharmacy_product_catalogue c ON c.product_id = p.id WHERE p.active"
                        + " AND (lower(p.display_name) LIKE :q OR lower(p.code) LIKE :q OR lower(coalesce(c.atc_code, '')) LIKE :prefix)"
                        + " ORDER BY p.display_name LIMIT 25")
                .setParameter("q", like(text)).setParameter("prefix", text.toLowerCase(Locale.ROOT) + "%"))
                .stream().map(r -> product(r, 0)).toList();
    }

    // ------------------------------------------------------ guideline review

    private static final String LINE_SELECT = "SELECT l.id, d.name, d.id, l.condition_text, l.atc_code, l.medication_text, l.status,"
            + " s.id, s.code, s.display_name, sc.atc_code, s.active, k.id, k.code, k.display_name, kc.atc_code, k.active"
            + " FROM stg_medicine_lines l JOIN diagnoses d ON d.id = l.diagnosis_id"
            + " LEFT JOIN pharmacy_products s ON s.id = l.suggested_product_id"
            + " LEFT JOIN pharmacy_product_catalogue sc ON sc.product_id = s.id"
            + " LEFT JOIN pharmacy_products k ON k.id = l.product_id"
            + " LEFT JOIN pharmacy_product_catalogue kc ON kc.product_id = k.id";

    private PageOf<GuidelineLineView> guidelineLines(String where, Map<String, Object> params, int page, int size) {
        Query countQ = em.createNativeQuery("SELECT count(*) FROM stg_medicine_lines l JOIN diagnoses d ON d.id = l.diagnosis_id" + where);
        Query listQ = em.createNativeQuery(LINE_SELECT + where + " ORDER BY d.name_key, l.medication_text LIMIT :size OFFSET :offset")
                .setParameter("size", size).setParameter("offset", page * size);
        params.forEach((k, v) -> {
            countQ.setParameter(k, v);
            listQ.setParameter(k, v);
        });
        List<GuidelineLineView> items = rows(listQ).stream().map(r -> new GuidelineLineView(uuid(r[0]), (String) r[1], uuid(r[2]),
                (String) r[3], (String) r[4], (String) r[5], (String) r[6], product(r, 7), product(r, 12))).toList();
        return PageOf.of(items, page, size, count(countQ.getSingleResult()));
    }

    // status: SUGGESTED, UNMATCHED, LINKED, IGNORED, or TO_REVIEW (the first two).
    @Transactional(readOnly = true)
    public PageOf<GuidelineLineView> guidelineLines(String status, String q, Integer pageNo, Integer sizeNo) {
        String s = status == null || status.isBlank() ? "TO_REVIEW" : status;
        String where = " WHERE (d.name_key LIKE :q OR lower(l.medication_text) LIKE :q)"
                + (s.equals("TO_REVIEW") ? " AND l.status IN ('SUGGESTED','UNMATCHED')" : " AND l.status = :s");
        Map<String, Object> params = s.equals("TO_REVIEW") ? Map.of("q", like(q)) : Map.of("q", like(q), "s", s);
        return guidelineLines(where, params, page(pageNo), size(sizeNo));
    }

    public record GuidelineCounts(long linked, long suggested, long unmatched, long ignored) {
    }

    @Transactional(readOnly = true)
    public GuidelineCounts guidelineCounts() {
        Object[] r = (Object[]) em.createNativeQuery("SELECT count(*) FILTER (WHERE status = 'LINKED'), count(*) FILTER (WHERE status = 'SUGGESTED'),"
                + " count(*) FILTER (WHERE status = 'UNMATCHED'), count(*) FILTER (WHERE status = 'IGNORED') FROM stg_medicine_lines").getSingleResult();
        return new GuidelineCounts(count(r[0]), count(r[1]), count(r[2]), count(r[3]));
    }

    // The same decision for every line naming the same medicine the same way
    // (one product is in the guideline for many diagnoses). Returns how many
    // lines it applied to.
    @Transactional
    public int resolveAllLike(UUID lineId, String action, UUID productId, UUID userId) {
        List<?> found = em.createNativeQuery("SELECT lower(medication_text) FROM stg_medicine_lines WHERE id = :id")
                .setParameter("id", lineId).getResultList();
        if (found.isEmpty()) {
            throw new ReferenceDataException("That guideline line doesn't exist.");
        }
        UUID target = productId;
        if ("LINK".equals(action) && target == null) {
            target = uuid(em.createNativeQuery("SELECT suggested_product_id FROM stg_medicine_lines WHERE id = :id")
                    .setParameter("id", lineId).getSingleResult());
        }
        List<Object> ids = em.createNativeQuery("SELECT id FROM stg_medicine_lines WHERE lower(medication_text) = :m"
                        + " AND status IN ('SUGGESTED','UNMATCHED')").setParameter("m", found.get(0)).getResultList();
        int done = 0;
        for (Object id : ids) {
            resolve(uuid(id), action, target, userId);
            done++;
        }
        return done;
    }

    // action: LINK (to productId, or the suggestion), IGNORE, or REOPEN.
    @Transactional
    public GuidelineLineView resolve(UUID lineId, String action, UUID productId, UUID userId) {
        List<Object[]> found = rows(em.createNativeQuery("SELECT diagnosis_id, suggested_product_id, status, medication_text FROM stg_medicine_lines WHERE id = :id")
                .setParameter("id", lineId));
        if (found.isEmpty()) {
            throw new ReferenceDataException("That guideline line doesn't exist.");
        }
        UUID diagnosisId = uuid(found.get(0)[0]);
        Timestamp now = Timestamp.from(clock.instant());
        switch (action == null ? "" : action) {
            case "LINK" -> {
                UUID target = productId != null ? productId : uuid(found.get(0)[1]);
                if (target == null) {
                    throw new ReferenceDataException("Choose the catalogue product this line means.");
                }
                catalogueProduct(target);
                em.createNativeQuery("INSERT INTO diagnosis_products (diagnosis_id, product_id, source, created_by, created_at)"
                                + " VALUES (:d, :p, 'STG', :u, :t) ON CONFLICT (diagnosis_id, product_id) DO NOTHING")
                        .setParameter("d", diagnosisId).setParameter("p", target).setParameter("u", userId).setParameter("t", now)
                        .executeUpdate();
                em.createNativeQuery("UPDATE stg_medicine_lines SET status = 'LINKED', product_id = :p, resolved_by = :u, resolved_at = :t WHERE id = :id")
                        .setParameter("p", target).setParameter("u", userId).setParameter("t", now).setParameter("id", lineId).executeUpdate();
            }
            case "IGNORE" -> em.createNativeQuery("UPDATE stg_medicine_lines SET status = 'IGNORED', product_id = NULL, resolved_by = :u,"
                            + " resolved_at = :t WHERE id = :id")
                    .setParameter("u", userId).setParameter("t", now).setParameter("id", lineId).executeUpdate();
            case "REOPEN" -> em.createNativeQuery("UPDATE stg_medicine_lines SET status = CASE WHEN suggested_product_id IS NULL"
                            + " THEN 'UNMATCHED' ELSE 'SUGGESTED' END, product_id = NULL, resolved_by = :u, resolved_at = :t"
                            + " WHERE id = :id AND status = 'IGNORED'")
                    .setParameter("u", userId).setParameter("t", now).setParameter("id", lineId).executeUpdate();
            default -> throw new ReferenceDataException("Choose to link or ignore the line.");
        }
        audit.append(userId, null, "STG_LINE_RESOLVED", "StgMedicineLine", lineId.toString(),
                AuditDetails.of("status", found.get(0)[2]), AuditDetails.of("action", action, "product", productId,
                        "line", found.get(0)[3]));
        return guidelineLines(" WHERE l.id = :id", Map.of("id", lineId), 0, 1).items().get(0);
    }

    @Transactional(readOnly = true)
    public GuidelineLineView guidelineLine(UUID lineId) {
        return guidelineLines(" WHERE l.id = :id", Map.of("id", lineId), 0, 1).items().get(0);
    }

    // ------------------------------------------- for prescribing (clinical)

    public record DiagnosisOption(UUID id, String code, String name, String conditionName) {
    }

    // The catalogue medicines linked to a diagnosis: what Generate Prescription
    // fills in when the diagnosis is chosen. Switched-off products are left out.
    @Transactional(readOnly = true)
    public List<ProductView> medicinesForPrescribing(UUID diagnosisId) {
        return rows(em.createNativeQuery("SELECT " + PRODUCT_COLUMNS + " FROM diagnosis_products dp"
                        + " JOIN pharmacy_products p ON p.id = dp.product_id LEFT JOIN pharmacy_product_catalogue c ON c.product_id = p.id"
                        + " WHERE dp.diagnosis_id = :d AND p.active ORDER BY p.display_name").setParameter("d", diagnosisId))
                .stream().map(r -> product(r, 0)).toList();
    }

    @Transactional(readOnly = true)
    public List<ConditionView> activeConditions() {
        return rows(em.createNativeQuery("SELECT g.id, g.name, g.active, 0 FROM diagnosis_condition_groups g WHERE g.active ORDER BY g.name_key"))
                .stream().map(r -> new ConditionView(uuid(r[0]), (String) r[1], (Boolean) r[2], 0)).toList();
    }
}
