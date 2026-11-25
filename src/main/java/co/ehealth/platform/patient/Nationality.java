package co.ehealth.platform.patient;

// The Add New Patient form's first question, as in the City of Tshwane's
// form. SOUTH_AFRICAN patients are identified by their SA ID number (which
// also says citizen or permanent resident); the others by their date of
// birth and sex, plus a passport or asylum/refugee permit number for
// NON_SOUTH_AFRICAN.
public enum Nationality {
    SOUTH_AFRICAN,
    NON_SOUTH_AFRICAN,
    NON_DOCUMENTED
}
