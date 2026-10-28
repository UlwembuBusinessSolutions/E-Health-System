package co.ehealth.platform.biometrics;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.util.UUID;

// What the operator recorded about a finger in a session instead of, or
// (LOW_QUALITY_ACCEPTED only) as well as, an image of it.
@Entity
@Table(name = "fingerprint_finger_annotations")
public class FingerAnnotation {

    @Id
    @GeneratedValue
    private UUID id;

    @Column(name = "session_id", nullable = false, updatable = false)
    private UUID sessionId;

    @Enumerated(EnumType.STRING)
    @Column(name = "finger_position", nullable = false, length = 15, updatable = false)
    private FingerPosition fingerPosition;

    @Enumerated(EnumType.STRING)
    @Column(name = "annotation_type", nullable = false, length = 25, updatable = false)
    private FingerAnnotationType annotationType;

    @Column(name = "note", length = 300, updatable = false)
    private String note;

    protected FingerAnnotation() {
    }

    public FingerAnnotation(UUID sessionId, FingerPosition fingerPosition, FingerAnnotationType annotationType,
                            String note) {
        this.sessionId = sessionId;
        this.fingerPosition = fingerPosition;
        this.annotationType = annotationType;
        this.note = note;
    }

    public UUID getId() {
        return id;
    }

    public UUID getSessionId() {
        return sessionId;
    }

    public FingerPosition getFingerPosition() {
        return fingerPosition;
    }

    public FingerAnnotationType getAnnotationType() {
        return annotationType;
    }

    public String getNote() {
        return note;
    }
}
