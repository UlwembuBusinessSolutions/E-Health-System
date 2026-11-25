package co.ehealth.platform.visit;

// The kind of visit. NEW and FOLLOW_UP are what the manual token desk and
// "Start visit" record; Add New Visit asks Tshwane's full list (V70).
public enum VisitType {
    NEW,
    FOLLOW_UP,
    EMERGENCY,
    ROUTINE_OUTPATIENT,
    SPECIAL_OUTPATIENT,
    MEDICATION_COLLECTION,
    ONLINE_CONSULTATION
}
