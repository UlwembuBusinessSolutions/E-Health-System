package co.ehealth.platform.reference;

import co.ehealth.platform.core.audit.AuditDetails;
import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.reference.ReferenceDataService.PageOf;
import co.ehealth.platform.reference.ReferenceDataService.ProductView;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

// System Settings -> Allergies -> Allergy (Tshwane's allergy list): code and
// name, added by hand or imported from a spreadsheet (allergy_code,
// allergy_name). The codes are ATC codes ("J01C" penicillins, "J01CA04"
// amoxicillin), so an allergy covers every Product Catalogue product whose
// ATC code starts with it: that is how Generate Prescription will warn about
// a medicine the patient is allergic to.
@Service
public class AllergyService {

    private final EntityManager em;
    private final AuditLogService audit;
    private final GuidelineImportService imports;
    private final Clock clock;

    public AllergyService(EntityManager em, AuditLogService audit, GuidelineImportService imports, Clock clock) {
        this.em = em;
        this.audit = audit;
        this.imports = imports;
        this.clock = clock;
    }

    // medicines: catalogue products it covers (by ATC code).
    public record AllergyView(UUID id, String code, String name, boolean active, long medicines) {
    }

    // When allergy a covers catalogue product p (catalogue c): its ATC code
    // falls under the allergy's code; or, for an allergy to one substance
    // (a 7-character code such as J01CA04 amoxicillin) where the catalogue only
    // records the class (J01CA), the product is in that class and its name
    // starts like the substance's (first four letters, so "Amoxycillin" and
    // "amoxicillin" agree). This leans towards warning, never away from it.
    static final String COVERS = "(c.atc_code IS NOT NULL AND (upper(c.atc_code) LIKE a.code_key || '%'"
            + " OR (length(a.code_key) = 7 AND upper(c.atc_code) = substr(a.code_key, 1, 5)"
            + " AND length(regexp_replace(a.name, '[^A-Za-z]', '', 'g')) >= 4"
            + " AND lower(p.display_name) LIKE lower(substr(regexp_replace(a.name, '[^A-Za-z]', '', 'g'), 1, 4)) || '%')))";

    private static final String COVERED = "(SELECT count(*) FROM pharmacy_product_catalogue c JOIN pharmacy_products p ON p.id = c.product_id"
            + " WHERE p.active AND " + COVERS + ")";

    static String codeKey(String code) {
        return code == null ? "" : code.trim().toUpperCase(Locale.ROOT).replaceAll("\\s+", "");
    }

    @SuppressWarnings("unchecked")
    private List<Object[]> rows(Query q) {
        return q.getResultList();
    }

    private static AllergyView view(Object[] r) {
        return new AllergyView((UUID) r[0], (String) r[1], (String) r[2], (Boolean) r[3], ((Number) r[4]).longValue());
    }

    @Transactional(readOnly = true)
    public PageOf<AllergyView> list(String q, Boolean activeOnly, Integer pageNo, Integer sizeNo) {
        int page = ReferenceDataService.page(pageNo), size = ReferenceDataService.size(sizeNo);
        String where = " FROM allergies a WHERE (lower(a.name) LIKE :q OR lower(a.code) LIKE :prefix)"
                + (Boolean.TRUE.equals(activeOnly) ? " AND a.active" : "");
        String text = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);
        long total = ((Number) em.createNativeQuery("SELECT count(*)" + where).setParameter("q", ReferenceDataService.like(q))
                .setParameter("prefix", text.replaceAll("[%_\\\\]", "") + "%").getSingleResult()).longValue();
        List<AllergyView> items = rows(em.createNativeQuery("SELECT a.id, a.code, a.name, a.active, " + COVERED + where
                        + " ORDER BY CASE WHEN lower(a.code) = :exact THEN 0 ELSE 1 END, a.code_key LIMIT :size OFFSET :offset")
                .setParameter("q", ReferenceDataService.like(q)).setParameter("prefix", text.replaceAll("[%_\\\\]", "") + "%")
                .setParameter("exact", text).setParameter("size", size).setParameter("offset", page * size))
                .stream().map(AllergyService::view).toList();
        return PageOf.of(items, page, size, total);
    }

    private AllergyView get(UUID id) {
        List<Object[]> found = rows(em.createNativeQuery("SELECT a.id, a.code, a.name, a.active, " + COVERED + " FROM allergies a WHERE a.id = :id")
                .setParameter("id", id));
        if (found.isEmpty()) {
            throw new ReferenceDataException("That allergy doesn't exist.");
        }
        return view(found.get(0));
    }

    private static String code(String code) {
        String value = codeKey(code);
        if (value.isEmpty()) {
            throw new ReferenceDataException("Enter the allergy code.");
        }
        if (value.length() > 20 || !value.matches("[A-Z0-9.\\-]+")) {
            throw new ReferenceDataException("An allergy code is letters and numbers, at most 20 (an ATC code such as J01C).");
        }
        return value;
    }

    @Transactional
    public AllergyView create(String codeText, String name, UUID userId) {
        String code = code(codeText);
        String value = ReferenceDataService.clean(name, 300, "allergy name");
        if (((Number) em.createNativeQuery("SELECT count(*) FROM allergies WHERE code_key = :k").setParameter("k", code)
                .getSingleResult()).longValue() > 0) {
            throw new ReferenceDataException("The allergy code " + code + " already exists.");
        }
        UUID id = UUID.randomUUID();
        Timestamp now = Timestamp.from(clock.instant());
        em.createNativeQuery("INSERT INTO allergies (id, code, code_key, name, created_by, created_at, updated_at) VALUES (:id, :c, :k, :n, :u, :t, :t)")
                .setParameter("id", id).setParameter("c", code).setParameter("k", code).setParameter("n", value)
                .setParameter("u", userId).setParameter("t", now).executeUpdate();
        audit.append(userId, null, "ALLERGY_CREATED", "Allergy", id.toString(), null, AuditDetails.of("code", code, "name", value));
        return get(id);
    }

    @Transactional
    public AllergyView update(UUID id, String codeText, String name, Boolean active, UUID userId) {
        AllergyView before = get(id);
        String code = codeText == null ? before.code() : code(codeText);
        String value = name == null ? before.name() : ReferenceDataService.clean(name, 300, "allergy name");
        boolean on = active == null ? before.active() : active;
        if (((Number) em.createNativeQuery("SELECT count(*) FROM allergies WHERE code_key = :k AND id <> :id")
                .setParameter("k", code).setParameter("id", id).getSingleResult()).longValue() > 0) {
            throw new ReferenceDataException("The allergy code " + code + " already exists.");
        }
        em.createNativeQuery("UPDATE allergies SET code = :c, code_key = :c, name = :n, active = :a, updated_at = :t WHERE id = :id")
                .setParameter("c", code).setParameter("n", value).setParameter("a", on)
                .setParameter("t", Timestamp.from(clock.instant())).setParameter("id", id).executeUpdate();
        audit.append(userId, null, "ALLERGY_UPDATED", "Allergy", id.toString(),
                AuditDetails.of("code", before.code(), "name", before.name(), "active", before.active()),
                AuditDetails.of("code", code, "name", value, "active", on));
        return get(id);
    }

    // The catalogue products an allergy covers.
    @Transactional(readOnly = true)
    public List<ProductView> medicines(UUID id) {
        get(id);
        return rows(em.createNativeQuery("SELECT p.id, p.code, p.display_name, c.atc_code, p.active FROM allergies a"
                        + " JOIN pharmacy_product_catalogue c ON TRUE JOIN pharmacy_products p ON p.id = c.product_id"
                        + " WHERE a.id = :id AND p.active AND " + COVERS + " ORDER BY p.display_name LIMIT 200")
                .setParameter("id", id))
                .stream().map(r -> new ProductView((UUID) r[0], (String) r[1], (String) r[2], (String) r[3], (Boolean) r[4])).toList();
    }

    public record AllergyImportSummary(String fileName, int rows, int added, int updated, int unchanged, int skipped,
                                       List<String> problems) {
    }

    // allergy_code / code and allergy_name / name columns (any order); a
    // header row is found in the first rows. Existing codes get the new name;
    // nothing is deleted.
    @Transactional
    public AllergyImportSummary importFile(String fileName, byte[] bytes, UUID userId) {
        List<List<String>> rows = SpreadsheetReader.read(fileName, bytes).values().stream().filter(s -> !s.isEmpty())
                .findFirst().orElseThrow(() -> new ReferenceDataException("The file is empty."));
        int header = -1, colCode = -1, colName = -1;
        for (int i = 0; i < Math.min(rows.size(), 10) && header < 0; i++) {
            List<String> cells = rows.get(i).stream().map(c -> c.trim().toLowerCase(Locale.ROOT).replace(' ', '_')).toList();
            int c = cells.indexOf("allergy_code") >= 0 ? cells.indexOf("allergy_code") : cells.indexOf("code");
            int n = cells.indexOf("allergy_name") >= 0 ? cells.indexOf("allergy_name") : cells.indexOf("name");
            if (c >= 0 && n >= 0) {
                header = i;
                colCode = c;
                colName = n;
            }
        }
        if (header < 0) {
            throw new ReferenceDataException("The file needs a header row with allergy_code and allergy_name.");
        }
        Map<String, String[]> existing = new HashMap<>();
        for (Object[] r : rows(em.createNativeQuery("SELECT code_key, name, CAST(id AS text) FROM allergies"))) {
            existing.put((String) r[0], new String[]{(String) r[1], (String) r[2]});
        }
        Map<String, String> incoming = new LinkedHashMap<>();
        List<String> problems = new ArrayList<>();
        int skipped = 0, count = 0;
        for (int i = header + 1; i < rows.size(); i++) {
            List<String> row = rows.get(i);
            String rawCode = colCode < row.size() ? row.get(colCode) : "";
            String rawName = colName < row.size() ? row.get(colName) : "";
            if (rawCode.isBlank() && rawName.isBlank()) {
                continue;
            }
            count++;
            String key = codeKey(rawCode);
            String name = rawName.trim().replaceAll("\\s+", " ");
            if (key.isEmpty() || name.isEmpty() || key.length() > 20 || !key.matches("[A-Z0-9.\\-]+") || name.length() > 300) {
                skipped++;
                if (problems.size() < 20) {
                    problems.add("Row " + (i + 1) + ": \"" + rawCode + "\" / \"" + rawName + "\" isn't a valid code and name.");
                }
                continue;
            }
            incoming.put(key, name); // a code twice in the file: the last name wins
        }
        Timestamp now = Timestamp.from(clock.instant());
        int added = 0, updated = 0, unchanged = 0;
        for (Map.Entry<String, String> e : incoming.entrySet()) {
            String[] before = existing.get(e.getKey());
            if (before == null) {
                em.createNativeQuery("INSERT INTO allergies (code, code_key, name, created_by, created_at, updated_at) VALUES (:c, :c, :n, :u, :t, :t)")
                        .setParameter("c", e.getKey()).setParameter("n", e.getValue()).setParameter("u", userId)
                        .setParameter("t", now).executeUpdate();
                added++;
            } else if (!before[0].equals(e.getValue())) {
                em.createNativeQuery("UPDATE allergies SET name = :n, updated_at = :t WHERE code_key = :c")
                        .setParameter("n", e.getValue()).setParameter("t", now).setParameter("c", e.getKey()).executeUpdate();
                updated++;
            } else {
                unchanged++;
            }
        }
        AllergyImportSummary summary = new AllergyImportSummary(fileName, count, added, updated, unchanged, skipped, problems);
        imports.record("ALLERGIES", fileName, summary, userId, now);
        audit.append(userId, null, "ALLERGIES_IMPORTED", "ReferenceDataImport", fileName, null,
                AuditDetails.of("rows", count, "added", added, "updated", updated, "skipped", skipped));
        return summary;
    }

    // ------------------------------------------------- for prescribing (clinical)

    public record AllergyConflict(UUID allergyId, String allergyCode, String allergyName, UUID productId, String productName,
                                  String atcCode) {
    }

    // Which of these products a patient with these allergies should not get:
    // each product whose ATC code falls under one of the allergy codes.
    @Transactional(readOnly = true)
    public List<AllergyConflict> conflicts(List<UUID> allergyIds, List<UUID> productIds) {
        if (allergyIds == null || allergyIds.isEmpty() || productIds == null || productIds.isEmpty()) {
            return List.of();
        }
        return rows(em.createNativeQuery("SELECT a.id, a.code, a.name, p.id, p.display_name, c.atc_code FROM allergies a"
                        + " JOIN pharmacy_product_catalogue c ON TRUE JOIN pharmacy_products p ON p.id = c.product_id"
                        + " WHERE a.id IN (:a) AND p.id IN (:p) AND " + COVERS
                        + " ORDER BY p.display_name, a.code_key")
                .setParameter("a", allergyIds).setParameter("p", productIds))
                .stream().map(r -> new AllergyConflict((UUID) r[0], (String) r[1], (String) r[2], (UUID) r[3], (String) r[4], (String) r[5]))
                .toList();
    }
}
