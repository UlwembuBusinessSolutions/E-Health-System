package co.ehealth.platform.triage;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.util.Set;

/**
 * The measurements taken with a vitals reading beyond temperature, respiration,
 * blood pressure and pulse. Null means not recorded.
 *
 * <p>Urinalysis: Clinical Services -> Vitals ticks each dipstick item that
 * needs intervention (Tshwane's form), stored as ABNORMAL; readings taken with
 * the earlier triage form graded some items (NEGATIVE, TRACE, ONE_PLUS ...).
 */
@Embeddable
public class AdditionalObservations {
    // Earlier triage form only.
    @Column(name = "trauma_present")
    public Boolean traumaPresent;
    @Column(name = "weight_kg")
    public Double weightKg;
    @Column(name = "height_cm")
    public Double heightCm;
    @Column(name = "glucose_mmol_l")
    public Double glucoseMmolL;
    @Column(name = "haemoglobin_gdl")
    public Double haemoglobinGdl;
    @Column(name = "urine_protein", length = 20)
    public String urineProtein;
    @Column(name = "urine_glucose", length = 20)
    public String urineGlucose;
    @Column(name = "urine_ketones", length = 20)
    public String urineKetones;
    @Column(name = "urine_blood", length = 20)
    public String urineBlood;
    @Column(name = "urine_leukocytes", length = 20)
    public String urineLeukocytes;
    @Column(name = "urine_nitrites", length = 20)
    public String urineNitrites;
    @Column(name = "urine_urobilinogen", length = 20)
    public String urineUrobilinogen;
    @Column(name = "urine_bilirubin", length = 20)
    public String urineBilirubin;
    @Column(name = "urine_ph", length = 20)
    public String urinePh;
    @Column(name = "urinalysis_note")
    public String urinalysisNote;
    @Column(name = "pregnancy_test", length = 20)
    public String pregnancyTest;
    // Only with a positive pregnancy test.
    @Column(name = "pregnancy_weeks")
    public Integer pregnancyWeeks;
    @Column(name = "rhesus_factor", length = 20)
    public String rhesusFactor;
    @Column(name = "head_circumference_cm")
    public Double headCircumferenceCm;
    @jakarta.persistence.Enumerated(jakarta.persistence.EnumType.STRING)
    @Column(name = "head_circumference_finding", length = 20)
    public HeadCircumferenceFinding headCircumferenceFinding;
    // Required when head circumference is captured at 24 months or older.
    @Column(name = "head_circumference_clinically_indicated", nullable = false)
    public boolean headCircumferenceClinicallyIndicated;
    // Mid-upper arm circumference.
    @Column(name = "muac_cm")
    public Double muacCm;
    @Column(name = "peak_flow_lpm")
    public Double peakFlowLpm;

    @com.fasterxml.jackson.annotation.JsonProperty(access = com.fasterxml.jackson.annotation.JsonProperty.Access.READ_ONLY)
    public Double getBmi() {
        return weightKg == null || heightCm == null || heightCm <= 0 ? null
                : Math.round(weightKg / Math.pow(heightCm / 100, 2) * 10) / 10.0;
    }

    private static final Set<String> GRADED = Set.of("NEGATIVE", "TRACE", "ONE_PLUS", "TWO_PLUS", "THREE_PLUS",
            "FOUR_PLUS", "ABNORMAL");
    private static final Set<String> TICKED = Set.of("ABNORMAL");

    public void validate() {
        positive(weightKg, "Weight (kg)");
        positive(heightCm, "Height (cm)");
        positive(glucoseMmolL, "Blood glucose (mmol/L)");
        positive(haemoglobinGdl, "Haemoglobin (g/dL)");
        positive(headCircumferenceCm, "Head circumference (cm)");
        if (headCircumferenceCm == null && headCircumferenceClinicallyIndicated) {
            throw new InvalidTriageCaptureException("Clinical indication requires a head circumference measurement.");
        }
        positive(muacCm, "MUAC (cm)");
        positive(peakFlowLpm, "Peak flow (L/min)");
        result(urineProtein, GRADED, "urine protein");
        result(urineGlucose, GRADED, "urine glucose");
        result(urineKetones, GRADED, "urine ketones");
        result(urineBlood, GRADED, "urine blood");
        result(urineLeukocytes, GRADED, "urine leukocytes");
        result(urineNitrites, Set.of("NEGATIVE", "POSITIVE", "ABNORMAL"), "urine nitrites");
        result(urineUrobilinogen, TICKED, "urine urobilinogen");
        result(urineBilirubin, TICKED, "urine bilirubin");
        result(urinePh, TICKED, "urine pH");
        // NOT_TESTED: asked about and deliberately not done (Clinical Services -> Vitals).
        result(pregnancyTest, Set.of("NEGATIVE", "POSITIVE", "INDETERMINATE", "NOT_TESTED"), "pregnancy test");
        result(rhesusFactor, Set.of("POSITIVE", "NEGATIVE", "NOT_DONE"), "rhesus factor");
        if (pregnancyWeeks != null) {
            if (!"POSITIVE".equals(pregnancyTest)) {
                throw new InvalidTriageCaptureException("Weeks of pregnancy go with a positive pregnancy test.");
            }
            if (pregnancyWeeks < 1 || pregnancyWeeks > 42) {
                throw new InvalidTriageCaptureException("Weeks of pregnancy must be between 1 and 42.");
            }
        }
        if (urinalysisNote != null && urinalysisNote.length() > 500) {
            throw new InvalidTriageCaptureException("The urinalysis note can be at most 500 characters.");
        }
    }

    public boolean isEmpty() {
        return weightKg == null && heightCm == null && glucoseMmolL == null && haemoglobinGdl == null
                && urineProtein == null && urineGlucose == null && urineKetones == null && urineBlood == null
                && urineLeukocytes == null && urineNitrites == null && urineUrobilinogen == null
                && urineBilirubin == null && urinePh == null && pregnancyTest == null && rhesusFactor == null
                && headCircumferenceCm == null && !headCircumferenceClinicallyIndicated && muacCm == null && peakFlowLpm == null
                && (urinalysisNote == null || urinalysisNote.isBlank());
    }

    private static void positive(Double value, String label) {
        if (value != null && (!Double.isFinite(value) || value <= 0))
            throw new InvalidTriageCaptureException(label + " must be a finite number greater than zero.");
    }
    private static void result(String value, Set<String> allowed, String label) {
        if (value != null && !allowed.contains(value))
            throw new InvalidTriageCaptureException("Invalid result for " + label + ".");
    }
}
