package co.ehealth.platform.patient;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.time.LocalDate;
import java.time.Period;
import java.util.UUID;

// Someone who depends on the patient (V65). Added and removed as a whole,
// like next of kin; never edited in place.
@Entity
@Table(name = "patient_dependants")
public class PatientDependant {

    @Id
    @GeneratedValue
    private UUID id;

    @Column(name = "patient_id", nullable = false)
    private UUID patientId;

    @Column(name = "first_name", nullable = false, length = 100)
    private String firstName;

    @Column(name = "last_name", nullable = false, length = 100)
    private String lastName;

    @Column(name = "id_number", length = 13)
    private String idNumber;

    @Column(name = "date_of_birth")
    private LocalDate dateOfBirth;

    // True when the date of birth was worked out from an age given at the desk.
    @Column(name = "date_of_birth_estimated", nullable = false)
    private boolean dateOfBirthEstimated;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private DependantRelationship relationship;

    @Column(name = "relationship_other", length = 60)
    private String relationshipOther;

    @Column(name = "dependant_code", length = 3)
    private String dependantCode;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "created_by_user_id")
    private UUID createdByUserId;

    protected PatientDependant() {
    }

    public PatientDependant(UUID patientId, String firstName, String lastName, String idNumber, LocalDate dateOfBirth,
                            boolean dateOfBirthEstimated, DependantRelationship relationship, String relationshipOther,
                            String dependantCode, Instant createdAt, UUID createdByUserId) {
        this.patientId = patientId;
        this.firstName = firstName;
        this.lastName = lastName;
        this.idNumber = idNumber;
        this.dateOfBirth = dateOfBirth;
        this.dateOfBirthEstimated = dateOfBirthEstimated;
        this.relationship = relationship;
        this.relationshipOther = relationshipOther;
        this.dependantCode = dependantCode;
        this.createdAt = createdAt;
        this.createdByUserId = createdByUserId;
    }

    // Age in whole years on the given day; null when no date of birth is known.
    public Integer ageOn(LocalDate day) {
        return dateOfBirth == null ? null : Period.between(dateOfBirth, day).getYears();
    }

    public UUID getId() {
        return id;
    }

    public UUID getPatientId() {
        return patientId;
    }

    public String getFirstName() {
        return firstName;
    }

    public String getLastName() {
        return lastName;
    }

    public String getIdNumber() {
        return idNumber;
    }

    public LocalDate getDateOfBirth() {
        return dateOfBirth;
    }

    public boolean isDateOfBirthEstimated() {
        return dateOfBirthEstimated;
    }

    public DependantRelationship getRelationship() {
        return relationship;
    }

    public String getRelationshipOther() {
        return relationshipOther;
    }

    public String getDependantCode() {
        return dependantCode;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
