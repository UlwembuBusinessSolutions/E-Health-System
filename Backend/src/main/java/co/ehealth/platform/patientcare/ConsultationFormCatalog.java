package co.ehealth.platform.patientcare;

import co.ehealth.platform.identity.Gender;
import co.ehealth.platform.patientcare.ClinicalFormCatalog.Audience;
import co.ehealth.platform.patientcare.ClinicalFormCatalog.Field;
import co.ehealth.platform.patientcare.ClinicalFormCatalog.Form;
import co.ehealth.platform.patientcare.ClinicalFormCatalog.Section;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

// The consultation forms of Patient Care -> Consultation (Tshwane's
// Outpatients consultation forms), read once from
// classpath:clinical-forms/consultation:
//
//   sections.json  the sub-forms ("Capture Respiratory System", "Progress
//                  notes"), each defined once and shared by every form that
//                  uses it;
//   forms.json     the forms ("Hypertension", "Adult ART initiation"): who
//                  they are for, and their sub-forms either in the four SOAP
//                  steps (subjective, objective, assessment, plan) or, for a
//                  form without steps, as one list.
//
// A form item is a sub-form to fill in ({section}) or something already on
// the record to look at ({view}: ALLERGIES, VITALS). notYetAvailable names
// Tshwane items not built here yet (charts, auto-classifications), so the
// screen can say so rather than leave them out silently.
@Component
public class ConsultationFormCatalog {

    public static final String GROUP = "CONSULTATION";
    public static final String GENERAL_FORM = "GENERAL_CONSULTATION";
    public static final List<String> STEPS = List.of("subjective", "objective", "assessment", "plan");
    public static final Set<String> VIEWS = Set.of("ALLERGIES", "VITALS");

    public enum Layout { SOAP, LIST }

    // shared: a sub-form many forms use; tshwaneRef: the Tshwane sub-form it
    // was taken from, for tracing it back.
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record SectionDef(String code, String title, Boolean shared, List<Field> fields, String tshwaneRef) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Item(String section, String view) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record FormDef(String code, String title, Layout layout, Audience audience,
                          Map<String, List<Item>> steps, List<Item> items, List<String> notYetAvailable) {

        // Every item of the form, in order (steps in SOAP order).
        public List<Item> allItems() {
            if (layout == Layout.LIST) {
                return items;
            }
            List<Item> all = new ArrayList<>();
            STEPS.forEach(step -> all.addAll(steps.getOrDefault(step, List.of())));
            return all;
        }

        public boolean hasSection(String sectionCode) {
            return allItems().stream().anyMatch(i -> sectionCode.equals(i.section()));
        }
    }

    private final Map<String, SectionDef> sections = new LinkedHashMap<>();
    private final Map<String, FormDef> forms = new LinkedHashMap<>();

    public ConsultationFormCatalog(ObjectMapper objectMapper) {
        List<SectionDef> sectionList = read(objectMapper, "sections.json", new TypeReference<>() {
        });
        List<FormDef> formList = read(objectMapper, "forms.json", new TypeReference<>() {
        });
        for (SectionDef section : sectionList) {
            if (sections.putIfAbsent(section.code(), section) != null) {
                throw new IllegalStateException("Consultation sub-form " + section.code() + " is defined twice");
            }
            if (section.title() == null || section.title().isBlank() || section.fields() == null || section.fields().isEmpty()) {
                throw new IllegalStateException("Consultation sub-form " + section.code() + " needs a title and fields");
            }
            ClinicalFormCatalog.check(asForm(section));
        }
        for (FormDef form : formList) {
            if (forms.putIfAbsent(form.code(), form) != null) {
                throw new IllegalStateException("Consultation form " + form.code() + " is defined twice");
            }
            check(form);
        }
        if (!forms.containsKey(GENERAL_FORM)) {
            throw new IllegalStateException("The general consultation form is missing");
        }
    }

    private static <T> T read(ObjectMapper objectMapper, String file, TypeReference<T> type) {
        try (InputStream in = new ClassPathResource("clinical-forms/consultation/" + file).getInputStream()) {
            return objectMapper.readValue(in, type);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read the consultation forms (" + file + ")", e);
        }
    }

    private void check(FormDef form) {
        if (form.title() == null || form.title().isBlank() || form.layout() == null) {
            throw new IllegalStateException("Consultation form " + form.code() + " needs a title and a layout");
        }
        if ((form.layout() == Layout.SOAP) != (form.steps() != null) || (form.layout() == Layout.LIST) != (form.items() != null)) {
            throw new IllegalStateException("Consultation form " + form.code() + ": steps don't match its layout");
        }
        if (form.steps() != null && !STEPS.containsAll(form.steps().keySet())) {
            throw new IllegalStateException("Consultation form " + form.code() + " has a step that isn't S, O, A or P");
        }
        List<Item> items = form.allItems();
        if (items.isEmpty()) {
            throw new IllegalStateException("Consultation form " + form.code() + " has nothing to fill in");
        }
        for (Item item : items) {
            boolean ok = item.section() != null ? item.view() == null && sections.containsKey(item.section())
                    : item.view() != null && VIEWS.contains(item.view());
            if (!ok) {
                throw new IllegalStateException("Consultation form " + form.code() + " names an unknown item " + item);
            }
        }
    }

    public FormDef form(String code) {
        FormDef form = forms.get(code);
        if (form == null) {
            throw new InvalidPatientCareException("That consultation form doesn't exist.");
        }
        return form;
    }

    public java.util.Collection<FormDef> forms() {
        return forms.values();
    }

    public boolean hasForm(String code) {
        return forms.containsKey(code);
    }

    public SectionDef section(String code) {
        SectionDef section = sections.get(code);
        if (section == null) {
            throw new InvalidPatientCareException("That part of the consultation form doesn't exist.");
        }
        return section;
    }

    public boolean hasSection(String code) {
        return sections.containsKey(code);
    }

    public boolean isFor(FormDef form, int age, int ageMonths, Gender sex) {
        return ClinicalFormCatalog.includes(form.audience(), age, ageMonths, sex);
    }

    // A sub-form as a one-section clinical form, so ClinicalFormCatalog's
    // checks and validation apply to it unchanged.
    public static Form asForm(SectionDef section) {
        return new Form(section.code(), GROUP, section.title(), null,
                List.of(new Section(section.title(), null, section.fields())));
    }
}
