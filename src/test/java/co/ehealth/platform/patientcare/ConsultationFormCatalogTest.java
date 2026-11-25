package co.ehealth.platform.patientcare;

import co.ehealth.platform.identity.Gender;
import co.ehealth.platform.patientcare.ConsultationFormCatalog.FormDef;
import co.ehealth.platform.patientcare.ConsultationFormCatalog.Layout;
import co.ehealth.platform.patientcare.ConsultationFormCatalog.SectionDef;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

// The consultation forms (classpath:clinical-forms/consultation): they load
// and pass every check, who each form is for, and the new kinds of question
// (tables, diagnoses, next-visit dates).
class ConsultationFormCatalogTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 25);
    private final ObjectMapper json = new ObjectMapper();
    private final ConsultationFormCatalog catalog = new ConsultationFormCatalog(json);
    private final ClinicalFormCatalog engine = new ClinicalFormCatalog(json);

    private boolean isFor(String form, int age, int months, Gender sex) {
        return catalog.isFor(catalog.form(form), age, months, sex);
    }

    @Test
    void everyFormLoadsWithItsSubForms() {
        FormDef hypertension = catalog.form("HYPERTENSION");
        assertEquals(Layout.SOAP, hypertension.layout());
        assertTrue(hypertension.hasSection("PRESENTING_COMPLAINTS"));
        assertTrue(hypertension.hasSection("EXAM_RESPIRATORY"));
        assertTrue(hypertension.hasSection("PROGRESS_NOTES"));
        // A form without steps: one list.
        FormDef pmtct = catalog.form("PMTCT");
        assertEquals(Layout.LIST, pmtct.layout());
        assertTrue(pmtct.hasSection("PROGRESS_NOTES"));
        assertTrue(catalog.hasForm(ConsultationFormCatalog.GENERAL_FORM));
    }

    @Test
    void sharedSubFormsAreDefinedOnce() {
        assertTrue(catalog.form("ADULT_MINOR_AILMENTS").hasSection("EXAM_RESPIRATORY"));
        assertTrue(catalog.form("ASTHMA").hasSection("EXAM_RESPIRATORY"));
        assertTrue(Boolean.TRUE.equals(catalog.section("EXAM_RESPIRATORY").shared()));
    }

    // Tshwane's rules: adult forms from 15; the IMCI forms by the child's age
    // in months; pregnancy forms for women and girls.
    @Test
    void formsAreForTheRightPatients() {
        assertTrue(isFor("ADULT_MINOR_AILMENTS", 15, 180, Gender.MALE));
        assertFalse(isFor("ADULT_MINOR_AILMENTS", 14, 179, Gender.MALE));
        assertTrue(isFor("CHILD_YOUNG_INFANT", 0, 1, Gender.FEMALE));
        assertFalse(isFor("CHILD_YOUNG_INFANT", 0, 2, Gender.FEMALE));
        assertTrue(isFor("CHILD_2M_TO_5Y", 0, 2, Gender.FEMALE));
        assertTrue(isFor("CHILD_2M_TO_5Y", 5, 71, Gender.FEMALE));
        assertFalse(isFor("CHILD_2M_TO_5Y", 6, 72, Gender.FEMALE));
        assertTrue(isFor("CHILD_6_TO_15Y", 6, 72, Gender.MALE));
        assertFalse(isFor("CHILD_6_TO_15Y", 15, 180, Gender.MALE));
        assertTrue(isFor("ANTENATAL_CARE", 25, 300, Gender.FEMALE));
        assertFalse(isFor("ANTENATAL_CARE", 25, 300, Gender.MALE));
        assertTrue(isFor("HYPERTENSION", 3, 36, Gender.MALE));
    }

    @Test
    void aTableKeepsItsFilledRowsOnly() {
        SectionDef lab = catalog.section("LAB_INVESTIGATIONS");
        Map<String, Object> clean = engine.validate(ConsultationFormCatalog.asForm(lab), 40, 480, Gender.MALE,
                Map.of("tests", List.of(Map.of("test", "FBC", "requestedOn", "2026-11-25"), Map.of("test", " "))), TODAY);
        assertEquals(List.of(Map.of("requestedOn", "2026-11-25", "test", "FBC")), clean.get("tests"));
        Map<?, ?> item = (Map<?, ?>) ((List<?>) ConsultationFormService.summary(lab, clean).get("items")).get(0);
        assertEquals("Date requested: 25/11/2026; Test requested: FBC", item.get("value"));
        assertThrows(InvalidPatientCareException.class, () -> engine.validate(ConsultationFormCatalog.asForm(lab), 40, 480,
                Gender.MALE, Map.of("tests", List.of(Map.of("colour", "red"))), TODAY));
    }

    @Test
    void aNextVisitMayBeInTheFutureButAnExaminationDateMayNot() {
        SectionDef followUp = catalog.section("FOLLOW_UP");
        Map<String, Object> clean = engine.validate(ConsultationFormCatalog.asForm(followUp), 40, 480, Gender.MALE,
                Map.of("nextVisit", "2026-12-20"), TODAY);
        assertEquals("2026-12-20", clean.get("nextVisit"));
        SectionDef lab = catalog.section("LAB_INVESTIGATIONS");
        assertThrows(InvalidPatientCareException.class, () -> engine.validate(ConsultationFormCatalog.asForm(lab), 40, 480,
                Gender.MALE, Map.of("tests", List.of(Map.of("requestedOn", "2026-12-20"))), TODAY));
    }

    @Test
    void diagnosesAreChosenFromTheCatalogue() {
        SectionDef diagnosis = catalog.section("DIAGNOSIS");
        Map<String, Object> clean = engine.validate(ConsultationFormCatalog.asForm(diagnosis), 40, 480, Gender.MALE,
                Map.of("diagnoses", List.of(Map.of("diagnosisId", "7b0c3f2e-1111-4a4a-9c9c-000000000001", "name", "ignored"))),
                TODAY);
        assertEquals(List.of(Map.of("diagnosisId", "7b0c3f2e-1111-4a4a-9c9c-000000000001")), clean.get("diagnoses"));
        assertThrows(InvalidPatientCareException.class, () -> engine.validate(ConsultationFormCatalog.asForm(diagnosis), 40,
                480, Gender.MALE, Map.of("diagnoses", List.of(Map.of("diagnosisId", "not-an-id"))), TODAY));
    }

    @Test
    void anExaminationReadsInWords() {
        SectionDef exam = catalog.section("EXAM_RESPIRATORY");
        Map<String, Object> clean = engine.validate(ConsultationFormCatalog.asForm(exam), 40, 480, Gender.MALE,
                Map.of("finding", "ABNORMAL", "comment", "Wheeze both bases"), TODAY);
        assertEquals(Map.of("title", "Respiratory system", "items", List.of(
                        Map.of("label", "Normal or abnormal", "value", "Abnormal"),
                        Map.of("label", "Comment", "value", "Wheeze both bases"))),
                ConsultationFormService.summary(exam, clean));
    }
}
