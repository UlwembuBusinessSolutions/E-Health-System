package co.ehealth.platform.visit;

// Add New Visit's "Vital location": where the patient goes first. VITALS is
// the vitals room (the usual path); CONSULTATION sends them straight to the
// consulting room, where vitals are taken or their skipping is explained
// (ConsultationService's vitals bypass).
public enum FirstStop {
    VITALS,
    CONSULTATION
}
