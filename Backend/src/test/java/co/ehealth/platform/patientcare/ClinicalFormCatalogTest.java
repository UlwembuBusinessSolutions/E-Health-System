package co.ehealth.platform.patientcare;

import co.ehealth.platform.identity.Gender;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

// The First Visit form definitions (classpath:clinical-forms/first-visit.json)
// and how answers are checked against them.
class ClinicalFormCatalogTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 18);
    private final ClinicalFormCatalog catalog = new ClinicalFormCatalog(new ObjectMapper());

    private List<String> codesFor(int age, Gender sex) {
        return catalog.forPatient("FIRST_VISIT", age, sex).stream().map(ClinicalFormCatalog.Form::code).toList();
    }

    @Test
    void anAdultGetsTheFourFirstVisitForms() {
        assertEquals(List.of("SOCIAL_PROFILE_ADULT", "LIFESTYLE_RISK", "EXISTING_CONDITIONS", "REPRODUCTIVE_HEALTH"),
                codesFor(30, Gender.FEMALE));
    }

    // Tshwane's age rules: adult forms from 16, the child social profile below
    // that, birth history under 2, risk factors 10 to 15.
    @Test
    void childrenGetTheChildrensForms() {
        assertEquals(List.of("SOCIAL_PROFILE_CHILD", "BIRTH_HISTORY", "LIFESTYLE_RISK", "EXISTING_CONDITIONS"),
                codesFor(1, Gender.MALE));
        assertEquals(List.of("SOCIAL_PROFILE_CHILD", "LIFESTYLE_RISK", "EXISTING_CONDITIONS"), codesFor(6, Gender.MALE));
        assertEquals(List.of("SOCIAL_PROFILE_CHILD", "LIFESTYLE_RISK", "RISK_FACTORS_10_15", "EXISTING_CONDITIONS"),
                codesFor(15, Gender.FEMALE));
        assertEquals(List.of("SOCIAL_PROFILE_ADULT", "LIFESTYLE_RISK", "EXISTING_CONDITIONS", "REPRODUCTIVE_HEALTH"),
                codesFor(16, Gender.FEMALE));
    }

    @Test
    void lifestyleAsksAChildAboutNutritionAndAnOlderPatientAboutAlcohol() {
        var child = catalog.forPatient(catalog.get("LIFESTYLE_RISK"), 8, Gender.MALE).sections().stream()
                .map(ClinicalFormCatalog.Section::title).toList();
        assertTrue(child.contains("Child health") && !child.contains("Alcohol"), child.toString());
        var teen = catalog.forPatient(catalog.get("LIFESTYLE_RISK"), 13, Gender.MALE).sections().stream()
                .map(ClinicalFormCatalog.Section::title).toList();
        assertTrue(!teen.contains("Child health") && teen.contains("Alcohol") && teen.contains("Sexual health"), teen.toString());
    }

    @Test
    void measurementsTakeDecimalsOnlyWhereTheFormAllows() {
        var birth = catalog.get("BIRTH_HISTORY");
        assertEquals(3.25, catalog.validate(birth, 0, Gender.FEMALE, Map.of("birthWeightKg", 3.25), TODAY).get("birthWeightKg"));
        var tooPrecise = assertThrows(InvalidPatientCareException.class,
                () -> catalog.validate(birth, 0, Gender.FEMALE, Map.of("birthWeightKg", 3.255), TODAY));
        assertEquals("Birth weight (kg): use at most 2 decimal places.", tooPrecise.getMessage());
        assertThrows(InvalidPatientCareException.class,
                () -> catalog.validate(birth, 0, Gender.FEMALE, Map.of("apgar1", 7.5), TODAY));
        assertEquals(8, catalog.validate(birth, 0, Gender.FEMALE, Map.of("apgar1", 8), TODAY).get("apgar1"));
    }

    @Test
    void maleReproductiveQuestionsAreOnlyForMenAndPsaOnlyFrom40() {
        var woman = catalog.forPatient(catalog.get("REPRODUCTIVE_HEALTH"), 45, Gender.FEMALE);
        assertFalse(woman.sections().stream().anyMatch(s -> s.title().equals("Male reproductive health")));
        var youngMan = catalog.forPatient(catalog.get("REPRODUCTIVE_HEALTH"), 30, Gender.MALE);
        var male = youngMan.sections().stream().filter(s -> s.title().equals("Male reproductive health")).findFirst().orElseThrow();
        assertFalse(male.fields().stream().anyMatch(f -> f.key().equals("psaResult")));
        var olderMan = catalog.forPatient(catalog.get("REPRODUCTIVE_HEALTH"), 45, Gender.MALE);
        assertTrue(olderMan.sections().stream().flatMap(s -> s.fields().stream()).anyMatch(f -> f.key().equals("psaResult")));
    }

    @Test
    void answersAreCleanedAndHiddenFollowUpsDropped() {
        var form = catalog.get("LIFESTYLE_RISK");
        Map<String, Object> clean = catalog.validate(form, 30, Gender.MALE, Map.of(
                "drinksAlcohol", "NO", "alcoholType", "Beer", "smokes", "YES", "smokingStartYear", 2010,
                "familyHistory", "  Diabetes (mother)  ", "screeningNotes", ""), TODAY);

        assertEquals(Map.of("drinksAlcohol", "NO", "smokes", "YES", "smokingStartYear", 2010,
                "familyHistory", "Diabetes (mother)"), clean);
    }

    @Test
    void answersThatDontFitTheFormAreRefused() {
        var form = catalog.get("LIFESTYLE_RISK");
        assertThrows(InvalidPatientCareException.class,
                () -> catalog.validate(form, 30, Gender.MALE, Map.of("smokes", "MAYBE"), TODAY));
        assertThrows(InvalidPatientCareException.class,
                () -> catalog.validate(form, 30, Gender.MALE, Map.of("mentalHealth", "HAPPY"), TODAY));
        assertThrows(InvalidPatientCareException.class,
                () -> catalog.validate(form, 30, Gender.MALE, Map.of("notAQuestion", "YES"), TODAY));
        var future = assertThrows(InvalidPatientCareException.class, () -> catalog.validate(form, 30, Gender.MALE,
                Map.of("smokes", "YES", "smokingStartYear", 2027), TODAY));
        assertEquals("Year started must be between 1900 and 2026.", future.getMessage());
        assertThrows(InvalidPatientCareException.class,
                () -> catalog.validate(form, 30, Gender.MALE, Map.of(), TODAY));
    }

    @Test
    void aFormNotMeantForThePatientIsRefused() {
        var e = assertThrows(InvalidPatientCareException.class, () -> catalog.validate(
                catalog.get("SOCIAL_PROFILE_ADULT"), 15, Gender.MALE, Map.of("employmentType", "UNEMPLOYED"), TODAY));
        assertEquals("Social profile (adult) isn't a form for this patient.", e.getMessage());
    }

    @Test
    void multiChoiceKeepsEachOptionOnce() {
        Map<String, Object> clean = catalog.validate(catalog.get("SOCIAL_PROFILE_ADULT"), 30, Gender.FEMALE,
                Map.of("cooking", List.of("GAS", "GAS", "COAL")), TODAY);
        assertEquals(List.of("GAS", "COAL"), clean.get("cooking"));
    }
}
