package co.ehealth.platform.triage;

// Which form recorded a vitals reading (V74). PHC_VITALS is Clinical Services
// -> Vitals, the only way vitals are taken now; SATS_TRIAGE readings were
// taken with the earlier emergency triage (TEWS score and colour) and stay on
// record as they were.
public enum VitalsForm {
    SATS_TRIAGE,
    PHC_VITALS
}
