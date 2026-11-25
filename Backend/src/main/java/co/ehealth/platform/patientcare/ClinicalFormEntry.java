package co.ehealth.platform.patientcare;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

// One saved set of answers to a clinical form (V76), already checked against
// the form's definition (ClinicalFormCatalog.validate()). Append-only: saving
// the form again adds an entry; the newest is the patient's current answer and
// the earlier ones are its history. visitId is null when it was updated from
// the patient record rather than during a visit (V78).
@Entity
@Table(name = "clinical_form_entries")
public class ClinicalFormEntry {

    @Id
    @GeneratedValue
    private UUID id;

    @Column(name = "patient_id", nullable = false, updatable = false)
    private UUID patientId;

    @Column(name = "visit_id", updatable = false)
    private UUID visitId;

    @Column(name = "form_code", nullable = false, updatable = false, length = 60)
    private String formCode;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "answers", nullable = false, updatable = false, columnDefinition = "jsonb")
    private Map<String, Object> answers;

    @Column(name = "recorded_by_user_id", nullable = false, updatable = false)
    private UUID recordedByUserId;

    @Column(name = "recorded_at", nullable = false, updatable = false)
    private Instant recordedAt;

    protected ClinicalFormEntry() {
    }

    public ClinicalFormEntry(UUID patientId, UUID visitId, String formCode, Map<String, Object> answers,
                             UUID recordedByUserId, Instant recordedAt) {
        this.patientId = patientId;
        this.visitId = visitId;
        this.formCode = formCode;
        this.answers = answers;
        this.recordedByUserId = recordedByUserId;
        this.recordedAt = recordedAt;
    }

    public UUID getId() {
        return id;
    }

    public UUID getPatientId() {
        return patientId;
    }

    public UUID getVisitId() {
        return visitId;
    }

    public String getFormCode() {
        return formCode;
    }

    public Map<String, Object> getAnswers() {
        return answers;
    }

    public UUID getRecordedByUserId() {
        return recordedByUserId;
    }

    public Instant getRecordedAt() {
        return recordedAt;
    }
}
