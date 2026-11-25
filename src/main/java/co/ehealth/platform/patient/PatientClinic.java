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

// One clinic (or hospital) a patient attends (V67): how and when they came to
// it, and the clinic's paper file number once it has one. A patient has one
// row per clinic; the REGISTERED_HERE row is where they were first registered.
@Entity
@Table(name = "patient_clinics")
public class PatientClinic {

    @Id
    @GeneratedValue
    private UUID id;

    @Column(name = "patient_id", nullable = false)
    private UUID patientId;

    @Column(name = "facility_id", nullable = false)
    private UUID facilityId;

    // Upper-cased; null until the clinic opens a paper file for them.
    @Column(name = "file_number", length = 20)
    private String fileNumber;

    @Enumerated(EnumType.STRING)
    @Column(name = "how_joined", nullable = false, length = 20)
    private ClinicJoinedHow howJoined;

    @Column(name = "joined_at", nullable = false)
    private Instant joinedAt;

    @Column(name = "joined_by_user_id")
    private UUID joinedByUserId;

    protected PatientClinic() {
    }

    public PatientClinic(UUID patientId, UUID facilityId, String fileNumber, ClinicJoinedHow howJoined,
                         Instant joinedAt, UUID joinedByUserId) {
        this.patientId = patientId;
        this.facilityId = facilityId;
        this.fileNumber = fileNumber;
        this.howJoined = howJoined;
        this.joinedAt = joinedAt;
        this.joinedByUserId = joinedByUserId;
    }

    // The clinic opens a paper file for a patient who joined without one.
    void giveFileNumber(String fileNumber) {
        this.fileNumber = fileNumber;
    }

    public UUID getId() {
        return id;
    }

    public UUID getPatientId() {
        return patientId;
    }

    public UUID getFacilityId() {
        return facilityId;
    }

    public String getFileNumber() {
        return fileNumber;
    }

    public ClinicJoinedHow getHowJoined() {
        return howJoined;
    }

    public Instant getJoinedAt() {
        return joinedAt;
    }
}
