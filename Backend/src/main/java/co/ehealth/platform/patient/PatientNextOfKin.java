package co.ehealth.platform.patient;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

// Someone to contact about the patient (V62). Added and removed as a whole,
// like patient guardians; never edited in place.
@Entity
@Table(name = "patient_next_of_kin")
public class PatientNextOfKin {

    @Id
    @GeneratedValue
    private UUID id;

    @Column(name = "patient_id", nullable = false)
    private UUID patientId;

    @Column(name = "first_name", nullable = false, length = 100)
    private String firstName;

    @Column(name = "last_name", nullable = false, length = 100)
    private String lastName;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private NextOfKinRelationship relationship;

    @Column(name = "contact_number", nullable = false, length = 20)
    private String contactNumber;

    @Column(length = 300)
    private String address;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "created_by_user_id")
    private UUID createdByUserId;

    protected PatientNextOfKin() {
    }

    public PatientNextOfKin(UUID patientId, String firstName, String lastName, NextOfKinRelationship relationship,
                            String contactNumber, String address, Instant createdAt, UUID createdByUserId) {
        this.patientId = patientId;
        this.firstName = firstName;
        this.lastName = lastName;
        this.relationship = relationship;
        this.contactNumber = contactNumber;
        this.address = address;
        this.createdAt = createdAt;
        this.createdByUserId = createdByUserId;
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

    public NextOfKinRelationship getRelationship() {
        return relationship;
    }

    public String getContactNumber() {
        return contactNumber;
    }

    public String getAddress() {
        return address;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
