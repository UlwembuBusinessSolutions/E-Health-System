package co.ehealth.platform.reference;

import co.ehealth.platform.core.audit.AuditDetails;
import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.diagnosis.Diagnosis;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

// Imports the Standard Treatment Guideline spreadsheet ("Standard Treatment
// Guideline medication linked to Diagnosis.xlsx": No, Condition Diagnosis,
// Diagnosis, Medication). Every row and every medicine line is kept
// (stg_medicine_lines), so nothing in the spreadsheet is lost:
//
//  - each condition and diagnosis is added if missing (a diagnosis already in
//    the catalogue, e.g. an ICD-10 one, is reused and gets the condition);
//  - each medicine line is matched to a Product Catalogue product by its
//    description: the same text (ignoring case, spaces and punctuation)
//    links it; otherwise the closest product with the same ATC code is kept
//    as a suggestion for an admin to confirm; otherwise it is left unmatched
//    (add the product to the catalogue, then link it).
//
// Importing again (an updated spreadsheet, or a new system) is safe: links
// are never duplicated, links added by hand are left alone, and a decision an
// admin made on a line is kept.
@Service
public class GuidelineImportService {

    private static final Pattern NOT_ALNUM = Pattern.compile("[^a-z0-9]+");
    private static final double SUGGEST_AT = 0.5;
    private static final String ATC = "[A-Z][0-9]{2}([A-Z]([A-Z]([0-9]{2})?)?)?";
    // A code-like first word (letters and digits, at least one of each) before the medicine's name.
    private static final Pattern LEADING_CODE = Pattern.compile("^((?=[A-Z0-9]*[0-9])(?=[A-Z0-9]*[A-Z])[A-Z0-9]{4,8})\\s+(?=[A-Za-z])");

    private final EntityManager em;
    private final AuditLogService audit;
    private final ObjectMapper json;
    private final Clock clock;

    public GuidelineImportService(EntityManager em, AuditLogService audit, ObjectMapper json, Clock clock) {
        this.em = em;
        this.audit = audit;
        this.json = json;
        this.clock = clock;
    }

    public record ImportSummary(String fileName, int rows, int conditionsAdded, int diagnosesAdded, int diagnosesUpdated,
                                int medicineLines, int linked, int suggested, int unmatched, int ignored, int linksAdded,
                                int keptDecisions, List<String> problems) {
    }

    private record Product(UUID id, String name, String atc, String key, Set<String> tokens) {
    }

    @Transactional
    public ImportSummary importFile(String fileName, byte[] bytes, UUID userId) {
        Map<String, List<List<String>>> sheets = SpreadsheetReader.read(fileName, bytes);
        List<List<String>> sheet = null;
        int header = -1;
        int colCondition = -1, colDiagnosis = -1, colMedication = -1;
        for (List<List<String>> rows : sheets.values()) {
            for (int i = 0; i < Math.min(rows.size(), 20) && header < 0; i++) {
                List<String> cells = rows.get(i).stream().map(c -> c.trim().toLowerCase(Locale.ROOT)).toList();
                int c = cells.indexOf("condition diagnosis"), d = cells.indexOf("diagnosis"), m = cells.indexOf("medication");
                if (c >= 0 && d >= 0 && m >= 0) {
                    sheet = rows;
                    header = i;
                    colCondition = c;
                    colDiagnosis = d;
                    colMedication = m;
                }
            }
            if (sheet != null) {
                break;
            }
        }
        if (sheet == null) {
            throw new ReferenceDataException("This isn't the treatment guideline sheet: it needs the columns Condition Diagnosis,"
                    + " Diagnosis and Medication.");
        }

        Instant now = clock.instant();
        Timestamp ts = Timestamp.from(now);
        List<String> problems = new ArrayList<>();
        Map<String, UUID> groups = new HashMap<>();
        for (Object[] r : rows("SELECT name_key, id FROM diagnosis_condition_groups")) {
            groups.put((String) r[0], (UUID) r[1]);
        }
        Map<String, UUID> diagnoses = new HashMap<>();
        Map<String, UUID> diagnosisGroup = new HashMap<>();
        for (Object[] r : rows("SELECT name_key, id, condition_group_id FROM diagnoses")) {
            diagnoses.put((String) r[0], (UUID) r[1]);
            diagnosisGroup.put((String) r[0], (UUID) r[2]);
        }
        List<Product> products = rows("SELECT p.id, p.display_name, c.atc_code FROM pharmacy_products p"
                + " JOIN pharmacy_product_catalogue c ON c.product_id = p.id WHERE p.active").stream()
                .map(r -> new Product((UUID) r[0], (String) r[1], r[2] == null ? null : ((String) r[2]).trim().toUpperCase(Locale.ROOT),
                        key((String) r[1]), tokens((String) r[1])))
                .toList();
        Map<String, Product> byKey = new HashMap<>();
        products.forEach(p -> byKey.putIfAbsent(p.key(), p));
        Map<String, Object[]> existingLines = new HashMap<>();
        for (Object[] r : rows("SELECT line_key, status, resolved_by, product_id FROM stg_medicine_lines")) {
            existingLines.put((String) r[0], r);
        }

        int rowCount = 0, conditionsAdded = 0, diagnosesAdded = 0, diagnosesUpdated = 0, lines = 0;
        int linked = 0, suggested = 0, unmatched = 0, ignored = 0, linksAdded = 0, kept = 0;
        Set<String> seenLines = new HashSet<>();
        for (int i = header + 1; i < sheet.size(); i++) {
            List<String> row = sheet.get(i);
            String diagnosisText = cell(row, colDiagnosis);
            if (diagnosisText.isEmpty()) {
                continue;
            }
            rowCount++;
            String conditionText = cell(row, colCondition);
            if (conditionText.isEmpty()) {
                conditionText = "Other";
            }
            conditionText = clip(conditionText, 150);
            diagnosisText = clip(diagnosisText, Diagnosis.MAX_NAME_LENGTH);

            String groupKey = Diagnosis.keyOf(conditionText);
            UUID groupId = groups.get(groupKey);
            if (groupId == null) {
                groupId = UUID.randomUUID();
                em.createNativeQuery("INSERT INTO diagnosis_condition_groups (id, name, name_key, created_by, created_at, updated_at)"
                                + " VALUES (:id, :n, :k, :u, :t, :t)")
                        .setParameter("id", groupId).setParameter("n", conditionText).setParameter("k", groupKey)
                        .setParameter("u", userId).setParameter("t", ts).executeUpdate();
                groups.put(groupKey, groupId);
                conditionsAdded++;
            }

            String diagnosisKey = Diagnosis.keyOf(diagnosisText);
            UUID diagnosisId = diagnoses.get(diagnosisKey);
            if (diagnosisId == null) {
                diagnosisId = UUID.randomUUID();
                em.createNativeQuery("INSERT INTO diagnoses (id, name, name_key, source, active, created_by, created_at, condition_group_id)"
                                + " VALUES (:id, :n, :k, 'STG', TRUE, :u, :t, :g)")
                        .setParameter("id", diagnosisId).setParameter("n", diagnosisText).setParameter("k", diagnosisKey)
                        .setParameter("u", userId).setParameter("t", ts).setParameter("g", groupId).executeUpdate();
                diagnoses.put(diagnosisKey, diagnosisId);
                diagnosisGroup.put(diagnosisKey, groupId);
                diagnosesAdded++;
            } else if (diagnosisGroup.get(diagnosisKey) == null) {
                em.createNativeQuery("UPDATE diagnoses SET condition_group_id = :g, updated_at = :t WHERE id = :id")
                        .setParameter("g", groupId).setParameter("t", ts).setParameter("id", diagnosisId).executeUpdate();
                diagnosisGroup.put(diagnosisKey, groupId);
                diagnosesUpdated++;
            }

            for (String raw : cell(row, colMedication).split("\\r?\\n")) {
                String line = raw.trim();
                if (line.isEmpty()) {
                    continue;
                }
                String[] parts = Arrays.stream(line.split("\t")).map(String::trim).filter(s -> !s.isEmpty()).toArray(String[]::new);
                // "J01CA<tab>Amoxycillin ...". Some codes in the sheet lost their first
                // characters ("1AE01" for M01AE01): a code-like first part is set aside
                // either way, and kept only when it is a valid ATC code.
                boolean codeFirst = parts.length > 1 && parts[0].matches("(?i)[A-Z0-9]{1,8}") && parts[0].matches(".*[0-9].*");
                String atc = codeFirst && parts[0].toUpperCase(Locale.ROOT).matches(ATC) ? parts[0].toUpperCase(Locale.ROOT) : null;
                String medication = clip(codeFirst ? String.join(" ", Arrays.copyOfRange(parts, 1, parts.length))
                        : String.join(" ", parts), 400);
                // The same damage with a space instead of a tab ("5AJ03 DOLUTEGRAVIR ...").
                java.util.regex.Matcher fragment = LEADING_CODE.matcher(medication);
                if (fragment.find()) {
                    String code = fragment.group(1).toUpperCase(Locale.ROOT);
                    if (atc == null && code.matches(ATC)) {
                        atc = code;
                    }
                    medication = medication.substring(fragment.end()).trim();
                }
                String lineKey = clip(diagnosisKey + "|" + key(medication), 600);
                if (!seenLines.add(lineKey)) {
                    continue;
                }
                lines++;

                Object[] before = existingLines.get(lineKey);
                boolean decided = before != null && before[2] != null;
                String status;
                UUID productId = null, suggestion = null;
                if (decided) {
                    status = (String) before[1];
                    productId = (UUID) before[3];
                    kept++;
                } else {
                    Product exact = byKey.get(key(medication));
                    if (exact != null) {
                        status = "LINKED";
                        productId = exact.id();
                    } else {
                        Product best = closest(products, medication, atc);
                        status = best == null ? "UNMATCHED" : "SUGGESTED";
                        suggestion = best == null ? null : best.id();
                    }
                }
                switch (status) {
                    case "LINKED" -> linked++;
                    case "SUGGESTED" -> suggested++;
                    case "UNMATCHED" -> unmatched++;
                    default -> ignored++;
                }
                if (before == null) {
                    em.createNativeQuery("INSERT INTO stg_medicine_lines (line_key, sheet_row, condition_text, diagnosis_text, atc_code,"
                                    + " medication_text, diagnosis_id, status, product_id, suggested_product_id, imported_at)"
                                    + " VALUES (:k, :row, :c, :d, :atc, :m, :did, :s, :p, :sp, :t)")
                            .setParameter("k", lineKey).setParameter("row", i + 1).setParameter("c", conditionText)
                            .setParameter("d", diagnosisText).setParameter("atc", atc).setParameter("m", medication)
                            .setParameter("did", diagnosisId).setParameter("s", status).setParameter("p", productId)
                            .setParameter("sp", suggestion).setParameter("t", ts).executeUpdate();
                } else {
                    em.createNativeQuery("UPDATE stg_medicine_lines SET sheet_row = :row, condition_text = :c, diagnosis_text = :d,"
                                    + " atc_code = :atc, medication_text = :m, diagnosis_id = :did, status = :s, product_id = :p,"
                                    + " suggested_product_id = CASE WHEN :decided THEN suggested_product_id ELSE :sp END,"
                                    + " imported_at = :t WHERE line_key = :k")
                            .setParameter("k", lineKey).setParameter("row", i + 1).setParameter("c", conditionText)
                            .setParameter("d", diagnosisText).setParameter("atc", atc).setParameter("m", medication)
                            .setParameter("did", diagnosisId).setParameter("s", status).setParameter("p", productId)
                            .setParameter("decided", decided).setParameter("sp", suggestion).setParameter("t", ts).executeUpdate();
                }
                if ("LINKED".equals(status) && productId != null) {
                    linksAdded += em.createNativeQuery("INSERT INTO diagnosis_products (diagnosis_id, product_id, source, created_by, created_at)"
                                    + " VALUES (:d, :p, 'STG', :u, :t) ON CONFLICT (diagnosis_id, product_id) DO NOTHING")
                            .setParameter("d", diagnosisId).setParameter("p", productId).setParameter("u", userId)
                            .setParameter("t", ts).executeUpdate();
                }
            }
        }
        if (rowCount == 0) {
            throw new ReferenceDataException("The sheet has no diagnoses under its header row.");
        }
        ImportSummary summary = new ImportSummary(fileName, rowCount, conditionsAdded, diagnosesAdded, diagnosesUpdated, lines,
                linked, suggested, unmatched, ignored, linksAdded, kept, problems);
        record("STG", fileName, summary, userId, ts);
        audit.append(userId, null, "STG_IMPORTED", "ReferenceDataImport", fileName, null,
                AuditDetails.of("rows", rowCount, "lines", lines, "linked", linked, "suggested", suggested,
                        "unmatched", unmatched, "linksAdded", linksAdded));
        return summary;
    }

    void record(String kind, String fileName, Object summary, UUID userId, Timestamp ts) {
        try {
            em.createNativeQuery("INSERT INTO reference_data_imports (kind, file_name, summary, imported_by, imported_at)"
                            + " VALUES (:k, :f, CAST(:s AS jsonb), :u, :t)")
                    .setParameter("k", kind).setParameter("f", clip(fileName == null ? "upload" : fileName, 255))
                    .setParameter("s", json.writeValueAsString(summary)).setParameter("u", userId).setParameter("t", ts)
                    .executeUpdate();
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    // The closest catalogue product to a guideline line: the same ATC code
    // (when the line has one) and the most words and strengths in common.
    private static Product closest(List<Product> products, String medication, String atc) {
        Set<String> words = tokens(medication);
        Product best = null;
        double bestScore = 0;
        for (Product p : products) {
            if (atc != null && p.atc() != null && !p.atc().startsWith(atc) && !atc.startsWith(p.atc())) {
                continue;
            }
            Set<String> common = new HashSet<>(words);
            common.retainAll(p.tokens());
            Set<String> all = new HashSet<>(words);
            all.addAll(p.tokens());
            double score = all.isEmpty() ? 0 : (double) common.size() / all.size();
            // The first word is the medicine's name: it must agree.
            String first = medication.trim().toLowerCase(Locale.ROOT).split("[^a-z]+", 2)[0];
            if (!first.isEmpty() && !p.name().toLowerCase(Locale.ROOT).startsWith(first.substring(0, Math.min(5, first.length())))) {
                continue;
            }
            if (score > bestScore) {
                bestScore = score;
                best = p;
            }
        }
        return bestScore >= SUGGEST_AT ? best : null;
    }

    static String key(String text) {
        return NOT_ALNUM.matcher(text == null ? "" : text.toLowerCase(Locale.ROOT)).replaceAll("");
    }

    static Set<String> tokens(String text) {
        return Arrays.stream(NOT_ALNUM.split(text == null ? "" : text.toLowerCase(Locale.ROOT)))
                .filter(t -> !t.isEmpty()).collect(Collectors.toCollection(HashSet::new));
    }

    private static String cell(List<String> row, int index) {
        return index < row.size() && row.get(index) != null ? row.get(index).trim() : "";
    }

    private static String clip(String text, int max) {
        String value = text.trim().replaceAll("[ \\t]+", " ").replaceAll("\\.{3,}$", "").trim();
        return value.length() > max ? value.substring(0, max) : value;
    }

    @SuppressWarnings("unchecked")
    private List<Object[]> rows(String sql) {
        return em.createNativeQuery(sql).getResultList();
    }

    public record ImportRecord(String kind, String fileName, Map<String, Object> summary, String importedBy, Instant importedAt) {
    }

    @Transactional(readOnly = true)
    @SuppressWarnings("unchecked")
    public List<ImportRecord> history(String kind) {
        List<Object[]> found = em.createNativeQuery("SELECT i.kind, i.file_name, CAST(i.summary AS text), u.first_name || ' ' || u.last_name,"
                        + " i.imported_at FROM reference_data_imports i LEFT JOIN users u ON u.id = i.imported_by"
                        + " WHERE i.kind = :k ORDER BY i.imported_at DESC LIMIT 10").setParameter("k", kind).getResultList();
        List<ImportRecord> out = new ArrayList<>();
        for (Object[] r : found) {
            Map<String, Object> summary;
            try {
                summary = json.readValue((String) r[2], LinkedHashMap.class);
            } catch (JsonProcessingException e) {
                summary = Map.of();
            }
            Object at = r[4];
            out.add(new ImportRecord((String) r[0], (String) r[1], summary, (String) r[3],
                    at instanceof Timestamp t ? t.toInstant() : at instanceof Instant x ? x : ((java.time.OffsetDateTime) at).toInstant()));
        }
        return out;
    }
}
