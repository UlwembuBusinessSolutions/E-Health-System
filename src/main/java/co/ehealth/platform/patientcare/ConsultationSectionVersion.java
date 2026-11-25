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

// One save of a consultation sub-form (V89). Append-only: never changed or
// removed, so every earlier version of what was recorded stays readable.
@Entity
@Table(name = "consultation_section_versions")
public class ConsultationSectionVersion {

    @Id
    @GeneratedValue
    private UUID id;

    @Column(name = "record_id", nullable = false, updatable = false)
    private UUID recordId;

    @Column(nullable = false, updatable = false)
    private int version;

    @Column(name = "form_code", nullable = false, updatable = false, length = 60)
    private String formCode;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "answers", nullable = false, updatable = false, columnDefinition = "jsonb")
    private Map<String, Object> answers;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "summary", nullable = false, updatable = false, columnDefinition = "jsonb")
    private Map<String, Object> summary;

    @Column(name = "recorded_by_user_id", nullable = false, updatable = false)
    private UUID recordedByUserId;

    @Column(name = "recorded_at", nullable = false, updatable = false)
    private Instant recordedAt;

    // Why a signed sub-form was changed (V90); null for an unsigned one.
    @Column(name = "change_reason", updatable = false, length = 500)
    private String changeReason;

    protected ConsultationSectionVersion() {
    }

    public ConsultationSectionVersion(ConsultationSectionRecord record, String changeReason) {
        this.changeReason = changeReason;
        this.recordId = record.getId();
        this.version = record.getVersion();
        this.formCode = record.getFormCode();
        this.answers = record.getAnswers();
        this.summary = record.getSummary();
        this.recordedByUserId = record.getRecordedByUserId();
        this.recordedAt = record.getRecordedAt();
    }

    public UUID getId() {
        return id;
    }

    public UUID getRecordId() {
        return recordId;
    }

    public int getVersion() {
        return version;
    }

    public String getFormCode() {
        return formCode;
    }

    public Map<String, Object> getAnswers() {
        return answers;
    }

    public Map<String, Object> getSummary() {
        return summary;
    }

    public UUID getRecordedByUserId() {
        return recordedByUserId;
    }

    public Instant getRecordedAt() {
        return recordedAt;
    }

    public String getChangeReason() {
        return changeReason;
    }
}
