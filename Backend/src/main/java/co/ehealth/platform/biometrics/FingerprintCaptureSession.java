package co.ehealth.platform.biometrics;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

// One sitting at the scanner: who, when, at which desk, with whose consent.
// Immutable once written (V60's own why-note on the append-only design).
@Entity
@Table(name = "fingerprint_capture_sessions")
public class FingerprintCaptureSession {

    @Id
    @GeneratedValue
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(name = "subject_type", nullable = false, length = 10, updatable = false)
    private FingerprintSubjectType subjectType;

    @Column(name = "subject_id", nullable = false, updatable = false)
    private UUID subjectId;

    @Enumerated(EnumType.STRING)
    @Column(name = "consent_given_by", nullable = false, length = 10, updatable = false)
    private ConsentGivenBy consentGivenBy;

    @Column(name = "station_id", nullable = false, length = 100, updatable = false)
    private String stationId;

    @Column(name = "device_model", nullable = false, length = 200, updatable = false)
    private String deviceModel;

    @Column(name = "captured_by_user_id", nullable = false, updatable = false)
    private UUID capturedByUserId;

    @Column(name = "captured_at", nullable = false, updatable = false)
    private Instant capturedAt;

    protected FingerprintCaptureSession() {
    }

    public FingerprintCaptureSession(FingerprintSubjectType subjectType, UUID subjectId,
                                     ConsentGivenBy consentGivenBy, String stationId, String deviceModel,
                                     UUID capturedByUserId, Instant capturedAt) {
        this.subjectType = subjectType;
        this.subjectId = subjectId;
        this.consentGivenBy = consentGivenBy;
        this.stationId = stationId;
        this.deviceModel = deviceModel;
        this.capturedByUserId = capturedByUserId;
        this.capturedAt = capturedAt;
    }

    public UUID getId() {
        return id;
    }

    public FingerprintSubjectType getSubjectType() {
        return subjectType;
    }

    public UUID getSubjectId() {
        return subjectId;
    }

    public ConsentGivenBy getConsentGivenBy() {
        return consentGivenBy;
    }

    public String getStationId() {
        return stationId;
    }

    public String getDeviceModel() {
        return deviceModel;
    }

    public UUID getCapturedByUserId() {
        return capturedByUserId;
    }

    public Instant getCapturedAt() {
        return capturedAt;
    }
}
