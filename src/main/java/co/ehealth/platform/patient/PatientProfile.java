package co.ehealth.platform.patient;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

// The demographic details on top of the core Patient record (V62), one row
// per patient. Kept apart from Patient so login, offline sync and patient
// migration, which all work on the core record, are untouched by it.
// Current values only: every change is written to patient_field_history by
// PatientProfileService, as edits to the core fields are.
@Entity
@Table(name = "patient_profiles")
public class PatientProfile {

    @Id
    @Column(name = "patient_id")
    private UUID patientId;

    @Enumerated(EnumType.STRING)
    @Column(length = 10)
    private PersonTitle title;

    @Enumerated(EnumType.STRING)
    @Column(name = "marital_status", length = 20)
    private MaritalStatus maritalStatus;

    @Column(name = "home_language", length = 30)
    private String homeLanguage;

    @Column(length = 40)
    private String religion;

    @Enumerated(EnumType.STRING)
    @Column(name = "population_group", length = 20)
    private PopulationGroup populationGroup;

    @Column(name = "citizenship_country", length = 2)
    private String citizenshipCountry;

    @Column(name = "alternative_contact_number", length = 20)
    private String alternativeContactNumber;

    @Column(length = 100)
    private String suburb;

    @Column(length = 100)
    private String city;

    @Enumerated(EnumType.STRING)
    @Column(length = 30)
    private Province province;

    @Column(name = "postal_code", length = 10)
    private String postalCode;

    @Column(length = 20)
    private String ward;

    @Enumerated(EnumType.STRING)
    @Column(name = "employment_status", length = 20)
    private EmploymentStatus employmentStatus;

    @Column(name = "employer_name", length = 150)
    private String employerName;

    @Column(length = 100)
    private String occupation;

    @Column(name = "work_contact_number", length = 20)
    private String workContactNumber;

    @Column(name = "work_address", length = 300)
    private String workAddress;

    @Column(name = "employer_email", length = 150)
    private String employerEmail;

    @Column(name = "employer_country", length = 2)
    private String employerCountry;

    @Column(name = "employer_province", length = 60)
    private String employerProvince;

    @Column(name = "employer_city", length = 100)
    private String employerCity;

    @Column(name = "employer_suburb", length = 100)
    private String employerSuburb;

    @Column(name = "employer_postal_code", length = 10)
    private String employerPostalCode;

    // The patient's gender (V69); their sex is Patient.gender.
    @Enumerated(EnumType.STRING)
    @Column(name = "gender_identity", length = 20)
    private GenderIdentity genderIdentity;

    // The patient's HPRS number (V70), shown on Add New Visit.
    @Column(name = "hprs_number", length = 20)
    private String hprsNumber;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "updated_by_user_id")
    private UUID updatedByUserId;

    protected PatientProfile() {
    }

    public PatientProfile(UUID patientId) {
        this.patientId = patientId;
    }

    // Sets every detail and returns the ones that changed, by field name, as
    // [old, new] text, for patient_field_history.
    public Map<String, String[]> apply(PatientProfileDetails details, UUID userId, Instant at) {
        PatientProfileDetails d = details.normalized();
        Map<String, String[]> changes = new LinkedHashMap<>();
        title = track(changes, "title", title, d.title());
        maritalStatus = track(changes, "maritalStatus", maritalStatus, d.maritalStatus());
        homeLanguage = track(changes, "homeLanguage", homeLanguage, d.homeLanguage());
        religion = track(changes, "religion", religion, d.religion());
        populationGroup = track(changes, "populationGroup", populationGroup, d.populationGroup());
        citizenshipCountry = track(changes, "citizenshipCountry", citizenshipCountry, d.citizenshipCountry());
        alternativeContactNumber = track(changes, "alternativeContactNumber", alternativeContactNumber,
                d.alternativeContactNumber());
        suburb = track(changes, "suburb", suburb, d.suburb());
        city = track(changes, "city", city, d.city());
        province = track(changes, "province", province, d.province());
        postalCode = track(changes, "postalCode", postalCode, d.postalCode());
        ward = track(changes, "ward", ward, d.ward());
        employmentStatus = track(changes, "employmentStatus", employmentStatus, d.employmentStatus());
        employerName = track(changes, "employerName", employerName, d.employerName());
        occupation = track(changes, "occupation", occupation, d.occupation());
        workContactNumber = track(changes, "workContactNumber", workContactNumber, d.workContactNumber());
        workAddress = track(changes, "workAddress", workAddress, d.workAddress());
        employerEmail = track(changes, "employerEmail", employerEmail, d.employerEmail());
        employerCountry = track(changes, "employerCountry", employerCountry, d.employerCountry());
        employerProvince = track(changes, "employerProvince", employerProvince, d.employerProvince());
        employerCity = track(changes, "employerCity", employerCity, d.employerCity());
        employerSuburb = track(changes, "employerSuburb", employerSuburb, d.employerSuburb());
        employerPostalCode = track(changes, "employerPostalCode", employerPostalCode, d.employerPostalCode());
        genderIdentity = track(changes, "genderIdentity", genderIdentity, d.genderIdentity());
        hprsNumber = track(changes, "hprsNumber", hprsNumber, d.hprsNumber());
        this.updatedAt = at;
        this.updatedByUserId = userId;
        return changes;
    }

    private static <T> T track(Map<String, String[]> changes, String field, T current, T next) {
        if (!Objects.equals(current, next)) {
            changes.put(field, new String[] {current == null ? null : current.toString(),
                    next == null ? null : next.toString()});
        }
        return next;
    }

    public PatientProfileDetails details() {
        return new PatientProfileDetails(title, maritalStatus, homeLanguage, religion, populationGroup,
                citizenshipCountry, alternativeContactNumber, suburb, city, province, postalCode, ward,
                employmentStatus, employerName, occupation, workContactNumber, workAddress, employerEmail, employerCountry,
                employerProvince, employerCity, employerSuburb, employerPostalCode, genderIdentity, hprsNumber);
    }

    public UUID getPatientId() {
        return patientId;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
