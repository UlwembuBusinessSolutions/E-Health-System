package co.ehealth.platform.patientcare;

import co.ehealth.platform.identity.Gender;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

// The clinical forms (Patient Care -> First Visit now, the consultation forms
// later), read once from classpath:clinical-forms/*.json. A form is defined
// in one place: the same definition is sent to the browser to draw the form
// and used here to check what comes back, so the two can't drift apart.
// Adding a form is adding it to a JSON file; answers are stored as JSON
// (ClinicalFormEntry), so no migration is needed.
@Component
public class ClinicalFormCatalog {

    // YEAR: a whole number from 1900 to this year.
    // ROWS: a table the clinician adds rows to (columns: the fields of a row).
    // DIAGNOSES: diagnoses picked from the diagnosis catalogue, stored as
    // [{diagnosisId}]; the service adds their code and name from the catalogue.
    public enum FieldType { YES_NO, CHOICE, MULTI, TEXT, LONG_TEXT, NUMBER, YEAR, DATE, ROWS, DIAGNOSES }

    public record Option(String value, String label) {
    }

    // Who a form, section or field is for; null limits mean "anyone". Ages are
    // whole years; minMonths/maxMonths are whole months, for the youngest
    // children (a form for babies under two months: maxMonths 1).
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Audience(Integer minAge, Integer maxAge, Gender sex, Integer minMonths, Integer maxMonths) {
        public boolean includes(int age, int ageMonths, Gender patientSex) {
            return (minAge == null || age >= minAge) && (maxAge == null || age <= maxAge)
                    && (minMonths == null || ageMonths >= minMonths) && (maxMonths == null || ageMonths <= maxMonths)
                    && (sex == null || sex == patientSex);
        }
    }

    // Shown only while another field of the form has this answer.
    public record ShowWhen(String field, String equals) {
    }

    // display: how a CHOICE is drawn ("SELECT" for a long list; chips otherwise).
    // decimals: how many decimal places a NUMBER takes (none: whole numbers).
    // allowFuture: a DATE that may be later than today (a next-visit date).
    // columns: the fields of one row of a ROWS table.
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Field(String key, String label, FieldType type, List<Option> options, String display,
                        Integer min, Integer max, Integer decimals, ShowWhen showWhen, Audience audience,
                        Boolean allowFuture, List<Field> columns) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Section(String title, Audience audience, List<Field> fields) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Form(String code, String group, String title, Audience audience, List<Section> sections) {
    }

    private static final int TEXT_MAX = 200;
    private static final int LONG_TEXT_MAX = 4000;
    private static final int ROWS_MAX = 50;
    private static final int DIAGNOSES_MAX = 20;

    private final Map<String, Form> forms = new LinkedHashMap<>();

    public ClinicalFormCatalog(ObjectMapper objectMapper) {
        try {
            Resource[] files = new PathMatchingResourcePatternResolver().getResources("classpath:clinical-forms/*.json");
            for (Resource file : files) {
                List<Form> defined = objectMapper.readValue(file.getInputStream(), new TypeReference<>() {
                });
                defined.forEach(this::register);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read the clinical form definitions", e);
        }
    }

    // A mistake in a definition should stop the application starting, not
    // surface as a broken form in a consultation room.
    private void register(Form form) {
        if (forms.putIfAbsent(form.code(), form) != null) {
            throw new IllegalStateException("Clinical form " + form.code() + " is defined twice");
        }
        check(form);
    }

    // The checks every form definition must pass (also the consultation
    // sections, ConsultationFormCatalog).
    static void check(Form form) {
        Map<String, Field> byKey = new LinkedHashMap<>();
        for (Section section : form.sections()) {
            for (Field field : section.fields()) {
                if (byKey.putIfAbsent(field.key(), field) != null) {
                    throw new IllegalStateException(form.code() + ": field " + field.key() + " is defined twice");
                }
                checkField(form.code(), field);
                if (field.type() == FieldType.ROWS) {
                    if (field.columns() == null || field.columns().isEmpty()) {
                        throw new IllegalStateException(form.code() + "." + field.key() + ": a table needs columns");
                    }
                    Set<String> columnKeys = new HashSet<>();
                    for (Field column : field.columns()) {
                        checkField(form.code() + "." + field.key(), column);
                        if (!columnKeys.add(column.key()) || column.type() == FieldType.ROWS
                                || column.type() == FieldType.DIAGNOSES || column.showWhen() != null) {
                            throw new IllegalStateException(form.code() + "." + field.key() + "." + column.key()
                                    + ": not a valid column");
                        }
                    }
                } else if (field.columns() != null) {
                    throw new IllegalStateException(form.code() + "." + field.key() + ": only a table has columns");
                }
            }
        }
        for (Field field : byKey.values()) {
            if (field.showWhen() != null && !byKey.containsKey(field.showWhen().field())) {
                throw new IllegalStateException(form.code() + "." + field.key() + ": showWhen names an unknown field");
            }
        }
    }

    private static void checkField(String where, Field field) {
        if (field.key() == null || field.key().isBlank() || field.label() == null || field.label().isBlank()
                || field.type() == null) {
            throw new IllegalStateException(where + ": a field needs a key, a label and a type");
        }
        boolean needsOptions = field.type() == FieldType.CHOICE || field.type() == FieldType.MULTI;
        if (needsOptions == (field.options() == null || field.options().isEmpty())) {
            throw new IllegalStateException(where + "." + field.key() + ": options don't match its type");
        }
    }

    public Form get(String code) {
        Form form = forms.get(code);
        if (form == null) {
            throw new InvalidPatientCareException("That form doesn't exist.");
        }
        return form;
    }

    // The forms of a group as this patient gets them: forms, sections and
    // fields meant for another age or sex are left out.
    public List<Form> forPatient(String group, int age, Gender sex) {
        return forms.values().stream()
                .filter(f -> f.group().equals(group) && includes(f.audience(), age, age * 12, sex))
                .map(f -> forPatient(f, age, sex))
                .toList();
    }

    public Form forPatient(Form form, int age, Gender sex) {
        return forPatient(form, age, age * 12, sex);
    }

    Form forPatient(Form form, int age, int ageMonths, Gender sex) {
        List<Section> sections = form.sections().stream()
                .filter(s -> includes(s.audience(), age, ageMonths, sex))
                .map(s -> new Section(s.title(), null,
                        s.fields().stream().filter(f -> includes(f.audience(), age, ageMonths, sex)).toList()))
                .filter(s -> !s.fields().isEmpty())
                .toList();
        return new Form(form.code(), form.group(), form.title(), null, sections);
    }

    static boolean includes(Audience audience, int age, int ageMonths, Gender sex) {
        return audience == null || audience.includes(age, ageMonths, sex);
    }

    // Checks the answers against the form as this patient gets it and returns
    // them cleaned: blank answers and answers to questions that aren't shown
    // (showWhen) are dropped. Anything else that doesn't fit is refused.
    public Map<String, Object> validate(Form form, int age, Gender sex, Map<String, Object> answers, LocalDate today) {
        return validate(form, age, age * 12, sex, answers, today);
    }

    public Map<String, Object> validate(Form form, int age, int ageMonths, Gender sex, Map<String, Object> answers,
                                        LocalDate today) {
        if (!includes(form.audience(), age, ageMonths, sex)) {
            throw new InvalidPatientCareException(form.title() + " isn't a form for this patient.");
        }
        Map<String, Field> fields = new LinkedHashMap<>();
        forPatient(form, age, ageMonths, sex).sections().forEach(s -> s.fields().forEach(f -> fields.put(f.key(), f)));
        Map<String, Object> given = answers == null ? Map.of() : answers;
        for (String key : given.keySet()) {
            if (!fields.containsKey(key)) {
                throw new InvalidPatientCareException("\"" + key + "\" isn't a question on " + form.title() + ".");
            }
        }
        Map<String, Object> clean = new LinkedHashMap<>();
        for (Field field : fields.values()) {
            Object value = normalise(field, given.get(field.key()), today);
            if (value != null) {
                clean.put(field.key(), value);
            }
        }
        // A question hidden by another answer keeps no answer.
        for (Field field : fields.values()) {
            ShowWhen when = field.showWhen();
            if (when != null && !Objects.equals(clean.get(when.field()), when.equals())) {
                clean.remove(field.key());
            }
        }
        if (clean.isEmpty()) {
            throw new InvalidPatientCareException("Answer at least one question before saving.");
        }
        return clean;
    }

    private static Object normalise(Field field, Object raw, LocalDate today) {
        if (raw == null || (raw instanceof String s && s.isBlank()) || (raw instanceof Collection<?> c && c.isEmpty())) {
            return null;
        }
        String label = field.label();
        return switch (field.type()) {
            case ROWS -> {
                if (!(raw instanceof Collection<?> given)) {
                    throw new InvalidPatientCareException(label + ": add rows to the table.");
                }
                List<Map<String, Object>> rows = new ArrayList<>();
                for (Object one : given) {
                    if (!(one instanceof Map<?, ?> row)) {
                        throw new InvalidPatientCareException(label + ": a row isn't valid.");
                    }
                    Map<String, Object> clean = new LinkedHashMap<>();
                    for (Object column : row.keySet()) {
                        if (field.columns().stream().noneMatch(c -> c.key().equals(column))) {
                            throw new InvalidPatientCareException(label + ": \"" + column + "\" isn't a column.");
                        }
                    }
                    for (Field column : field.columns()) {
                        Object value = normalise(column, row.get(column.key()), today);
                        if (value != null) {
                            clean.put(column.key(), value);
                        }
                    }
                    if (!clean.isEmpty()) {
                        rows.add(clean);
                    }
                }
                if (rows.size() > ROWS_MAX) {
                    throw new InvalidPatientCareException(label + " can have at most " + ROWS_MAX + " rows.");
                }
                yield rows.isEmpty() ? null : rows;
            }
            case DIAGNOSES -> {
                if (!(raw instanceof Collection<?> given)) {
                    throw new InvalidPatientCareException(label + ": choose diagnoses from the list.");
                }
                Set<String> seen = new HashSet<>();
                List<Map<String, Object>> picked = new ArrayList<>();
                for (Object one : given) {
                    Object id = one instanceof Map<?, ?> m ? m.get("diagnosisId") : null;
                    try {
                        String clean = java.util.UUID.fromString(String.valueOf(id)).toString();
                        if (seen.add(clean)) {
                            picked.add(new LinkedHashMap<>(Map.of("diagnosisId", clean)));
                        }
                    } catch (IllegalArgumentException e) {
                        throw new InvalidPatientCareException(label + ": choose diagnoses from the list.");
                    }
                }
                if (picked.size() > DIAGNOSES_MAX) {
                    throw new InvalidPatientCareException(label + ": at most " + DIAGNOSES_MAX + " diagnoses.");
                }
                yield picked;
            }
            case YES_NO -> {
                if (!"YES".equals(raw) && !"NO".equals(raw)) {
                    throw new InvalidPatientCareException(label + ": answer yes or no.");
                }
                yield raw;
            }
            case CHOICE -> requireOption(field, raw);
            case MULTI -> {
                if (!(raw instanceof Collection<?> chosen)) {
                    throw new InvalidPatientCareException(label + ": choose from the list.");
                }
                Set<Object> seen = new HashSet<>();
                List<Object> values = new ArrayList<>();
                for (Object one : chosen) {
                    if (seen.add(requireOption(field, one))) {
                        values.add(one);
                    }
                }
                yield values;
            }
            case TEXT, LONG_TEXT -> {
                int max = field.type() == FieldType.TEXT ? TEXT_MAX : LONG_TEXT_MAX;
                if (!(raw instanceof String text)) {
                    throw new InvalidPatientCareException(label + ": enter text.");
                }
                if (text.trim().length() > max) {
                    throw new InvalidPatientCareException(label + " can be at most " + max + " characters.");
                }
                yield text.trim();
            }
            case NUMBER, YEAR -> {
                int decimals = field.type() == FieldType.NUMBER && field.decimals() != null ? field.decimals() : 0;
                if (!(raw instanceof Number number)) {
                    throw new InvalidPatientCareException(label + ": enter a number.");
                }
                java.math.BigDecimal value = new java.math.BigDecimal(number.toString()).stripTrailingZeros();
                if (Math.max(value.scale(), 0) > decimals) {
                    throw new InvalidPatientCareException(label + (decimals == 0 ? ": enter a whole number."
                            : ": use at most " + decimals + " decimal place" + (decimals == 1 ? "." : "s.")));
                }
                boolean year = field.type() == FieldType.YEAR;
                long min = year ? 1900 : field.min() == null ? 0 : field.min();
                long max = year ? today.getYear() : field.max() == null ? Integer.MAX_VALUE : field.max();
                if (value.compareTo(java.math.BigDecimal.valueOf(min)) < 0 || value.compareTo(java.math.BigDecimal.valueOf(max)) > 0) {
                    throw new InvalidPatientCareException(label + " must be between " + min + " and " + max + ".");
                }
                yield decimals == 0 ? (Object) value.intValueExact() : (Object) value.doubleValue();
            }
            case DATE -> {
                try {
                    LocalDate date = LocalDate.parse(String.valueOf(raw));
                    if (date.getYear() < 1900 || date.isAfter(today.plusYears(5))) {
                        throw new InvalidPatientCareException(label + ": enter a real date.");
                    }
                    if (date.isAfter(today) && !Boolean.TRUE.equals(field.allowFuture())) {
                        throw new InvalidPatientCareException(label + " can't be in the future.");
                    }
                    yield date.toString();
                } catch (DateTimeParseException e) {
                    throw new InvalidPatientCareException(label + ": enter a date.");
                }
            }
        };
    }

    private static Object requireOption(Field field, Object raw) {
        if (field.options().stream().noneMatch(o -> o.value().equals(raw))) {
            throw new InvalidPatientCareException(field.label() + ": choose from the list.");
        }
        return raw;
    }
}
