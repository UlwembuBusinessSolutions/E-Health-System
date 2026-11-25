package co.ehealth.platform.patient;

import java.util.Locale;

// The optional demographic details captured at registration on top of the
// core Patient fields (patient_profiles, V62-V64). Every field may be null.
//
// Countries are ISO 3166-1 two-letter codes (ZA, ZW, ...). citizenshipCountry
// is always ZA for an SA citizen and another country for a permanent resident
// (the ID number says which). The employer details (name, occupation, work
// number and email, and the workplace address: street, suburb, city,
// province, country and area code) only apply to an employed patient.
// genderIdentity is the patient's gender (V69), separate from their sex.
// hprsNumber is their HPRS (Health Patient Registration System) number (V70).
public record PatientProfileDetails(PersonTitle title, MaritalStatus maritalStatus, String homeLanguage,
                                    String religion, PopulationGroup populationGroup, String citizenshipCountry,
                                    String alternativeContactNumber, String suburb, String city, Province province,
                                    String postalCode, String ward, EmploymentStatus employmentStatus,
                                    String employerName, String occupation, String workContactNumber,
                                    String workAddress, String employerEmail, String employerCountry,
                                    String employerProvince, String employerCity, String employerSuburb,
                                    String employerPostalCode, GenderIdentity genderIdentity,
                                    String hprsNumber) {

    public static final String SOUTH_AFRICA = "ZA";

    public static PatientProfileDetails empty() {
        return new PatientProfileDetails(null, null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null, null, null);
    }

    // Blank strings become null so "cleared" and "never given" read the same;
    // country codes are upper-cased.
    public PatientProfileDetails normalized() {
        return new PatientProfileDetails(title, maritalStatus, clean(homeLanguage), clean(religion), populationGroup,
                code(citizenshipCountry), clean(alternativeContactNumber), clean(suburb), clean(city), province,
                clean(postalCode), clean(ward), employmentStatus, clean(employerName), clean(occupation),
                clean(workContactNumber), clean(workAddress), clean(employerEmail), code(employerCountry),
                clean(employerProvince), clean(employerCity), clean(employerSuburb), clean(employerPostalCode),
                genderIdentity, code(hprsNumber));
    }

    public PatientProfileDetails withCitizenshipCountry(String country) {
        return new PatientProfileDetails(title, maritalStatus, homeLanguage, religion, populationGroup, country,
                alternativeContactNumber, suburb, city, province, postalCode, ward, employmentStatus, employerName,
                occupation, workContactNumber, workAddress, employerEmail, employerCountry, employerProvince,
                employerCity, employerSuburb, employerPostalCode, genderIdentity, hprsNumber);
    }

    public boolean hasEmployerDetails() {
        return employerName != null || occupation != null || workContactNumber != null || workAddress != null
                || employerEmail != null || employerCountry != null || employerProvince != null
                || employerCity != null || employerSuburb != null || employerPostalCode != null;
    }

    private static String clean(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static String code(String value) {
        String cleaned = clean(value);
        return cleaned == null ? null : cleaned.toUpperCase(Locale.ROOT);
    }
}
