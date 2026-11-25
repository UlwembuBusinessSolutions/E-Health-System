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

// What is currently recorded on one consultation sub-form during a visit
// (V89): one per visit and sub-form. Every save also adds a
// ConsultationSectionVersion, so this row is only the latest of them.
// summary: the answers in words as recorded ({title, items: [{label, value}]}).
@Entity
@Table(name = "consultation_section_records")
public class ConsultationSectionRecord {

    @Id
    @GeneratedValue
    private UUID id;

    @Column(name = "visit_id", nullable = false, updatable = false)
    private UUID visitId;

    @Column(name = "patient_id", nullable = false, updatable = false)
    private UUID patientId;

    @Column(name = "section_code", nullable = false, updatable = false, length = 80)
    private String sectionCode;

    @Column(name = "form_code", nullable = false, length = 60)
    private String formCode;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "answers", nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> answers;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "summary", nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> summary;

    @Column(nullable = false)
    private int version;

    @Column(name = "first_recorded_at", nullable = false, updatable = false)
    private Instant firstRecordedAt;

    @Column(name = "recorded_by_user_id", nullable = false)
    private UUID recordedByUserId;

    @Column(name = "recorded_at", nullable = false)
    private Instant recordedAt;

    protected ConsultationSectionRecord() {
    }

    public ConsultationSectionRecord(UUID visitId, UUID patientId, String sectionCode, Instant now) {
        this.visitId = visitId;
        this.patientId = patientId;
        this.sectionCode = sectionCode;
        this.firstRecordedAt = now;
    }

    // The next version of the answers; returns its number.
    public int record(String formCode, Map<String, Object> answers, Map<String, Object> summary, UUID userId,
                      Instant now) {
        this.formCode = formCode;
        this.answers = answers;
        this.summary = summary;
        this.recordedByUserId = userId;
        this.recordedAt = now;
        return ++version;
    }

    public UUID getId() {
        return id;
    }

    public UUID getVisitId() {
        return visitId;
    }

    public UUID getPatientId() {
        return patientId;
    }

    public String getSectionCode() {
        return sectionCode;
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

    public int getVersion() {
        return version;
    }

    public Instant getFirstRecordedAt() {
        return firstRecordedAt;
    }

    public UUID getRecordedByUserId() {
        return recordedByUserId;
    }

    public Instant getRecordedAt() {
        return recordedAt;
    }
}
