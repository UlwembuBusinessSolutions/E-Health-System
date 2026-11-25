package co.ehealth.platform.triage;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

// The measurements taken with a vitals reading (AdditionalObservations).
class VitalsTest {

    @Test void optionalValuesAndNegativeResultsRemainDistinct() throws Exception {
        var mapper = new ObjectMapper();
        var a = mapper.readValue("{\"weightKg\":72.5,\"heightCm\":170,\"urineKetones\":\"NEGATIVE\",\"pregnancyTest\":\"INDETERMINATE\"}", AdditionalObservations.class);
        a.validate();
        assertEquals(25.1, a.getBmi());
        assertNull(a.traumaPresent); assertNull(a.glucoseMmolL); assertNull(a.urineProtein);
        var json = mapper.readTree(mapper.writeValueAsString(a));
        assertEquals("NEGATIVE", json.get("urineKetones").asText());
        assertEquals("INDETERMINATE", json.get("pregnancyTest").asText());
        assertEquals(25.1, json.get("bmi").asDouble());
        a.heightCm = null; assertNull(a.getBmi());
    }

    @Test void rejectsInvalidNumbersAndUnsupportedResults() {
        for (double bad : new double[]{0, -1, Double.NaN, Double.POSITIVE_INFINITY}) {
            var a = new AdditionalObservations(); a.weightKg = bad;
            assertThrows(InvalidTriageCaptureException.class, a::validate);
            var b = new AdditionalObservations(); b.muacCm = bad;
            assertThrows(InvalidTriageCaptureException.class, b::validate);
        }
        var a = new AdditionalObservations(); a.pregnancyTest = "NORMAL";
        assertThrows(InvalidTriageCaptureException.class, a::validate);
        a.pregnancyTest = null; a.urineKetones = "unknown";
        assertThrows(InvalidTriageCaptureException.class, a::validate);
        a.urineKetones = null; a.rhesusFactor = "MAYBE";
        assertThrows(InvalidTriageCaptureException.class, a::validate);
    }

    @Test void urinalysisItemsTickedOnTheFormAreAbnormal() {
        var a = new AdditionalObservations();
        a.urineBlood = "ABNORMAL"; a.urineUrobilinogen = "ABNORMAL"; a.urineBilirubin = "ABNORMAL"; a.urinePh = "ABNORMAL";
        a.urinalysisNote = "Cloudy";
        a.validate();
        a.urinePh = "TRACE";
        assertThrows(InvalidTriageCaptureException.class, a::validate);
    }

    @Test void weeksOfPregnancyGoWithAPositiveTest() {
        var a = new AdditionalObservations(); a.pregnancyTest = "NEGATIVE"; a.pregnancyWeeks = 12;
        assertThrows(InvalidTriageCaptureException.class, a::validate);
        a.pregnancyTest = "POSITIVE"; a.validate();
        a.pregnancyWeeks = 43;
        assertThrows(InvalidTriageCaptureException.class, a::validate);
    }

    @Test void emptyMeansNothingWasMeasured() {
        var a = new AdditionalObservations();
        assertTrue(a.isEmpty());
        a.urinalysisNote = "  ";
        assertTrue(a.isEmpty());
        a.peakFlowLpm = 420.0;
        assertFalse(a.isEmpty());
    }

    @Test void clientCannotOverrideCalculatedBmi() throws Exception {
        var a = new ObjectMapper().readValue("{\"weightKg\":72.5,\"heightCm\":170,\"bmi\":99}", AdditionalObservations.class);
        assertEquals(25.1, a.getBmi());
    }
}
