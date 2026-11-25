package co.ehealth.platform.patient;

// A patient's standing, Tshwane's "Nationality" (V66):
//   SA_CITIZEN / PERMANENT_RESIDENT  South African: read from the SA ID
//                                    number's own 11th digit (0 = citizen)
//   FOREIGN_NATIONAL                 Non-South African: a passport and/or an
//                                    asylum or refugee permit, no SA ID
//   UNDOCUMENTED                     Non-Documented: no document at all
// Only the first two have an SA ID number (a CHECK constraint keeps it so).
// The country they are a citizen of is patient_profiles.citizenship_country.
public enum CitizenshipStatus {
    SA_CITIZEN,
    PERMANENT_RESIDENT,
    FOREIGN_NATIONAL,
    UNDOCUMENTED;

    public boolean hasSaIdNumber() {
        return this == SA_CITIZEN || this == PERMANENT_RESIDENT;
    }
}
