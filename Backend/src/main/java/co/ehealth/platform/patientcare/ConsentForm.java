package co.ehealth.platform.patientcare;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

// A signed consent to, or refusal of, a test, treatment or procedure on a
// visit (V76). Immutable: nothing on a signed form changes, and a change of
// mind is a new form. The signatures themselves are in object storage
// (ConsentSignatureStorage), keyed by this form's id.
@Entity
@Table(name = "consent_forms")
public class ConsentForm {

    public enum Decision { CONSENT, REFUSAL }

    // Who signed for the patient.
    public enum Signer { PATIENT, GUARDIAN }

    // What the signer of a refusal acknowledges (Tshwane's "Refusal of clinic
    // treatment form"); the wording is the browser's.
    public enum Acknowledgement {
        CONDITION_EXPLAINED, REASON_EXPLAINED, NATURE_EXPLAINED, RISKS_AND_BENEFITS_EXPLAINED,
        QUESTIONS_ANSWERED, UNDERSTANDS_RISK_OF_REFUSING
    }

    @Id
    @GeneratedValue
    private UUID id;

    @Column(name = "visit_id", nullable = false, updatable = false)
    private UUID visitId;

    @Column(name = "patient_id", nullable = false, updatable = false)
    private UUID patientId;

    @Column(name = "facility_id", nullable = false, updatable = false)
    private UUID facilityId;

    @Enumerated(EnumType.STRING)
    @Column(name = "decision", nullable = false, updatable = false, length = 10)
    private Decision decision;

    @Column(name = "procedure_description", nullable = false, updatable = false, length = 500)
    private String procedureDescription;

    @Enumerated(EnumType.STRING)
    @Column(name = "signed_by", nullable = false, updatable = false, length = 10)
    private Signer signedBy;

    @Column(name = "guardian_name", updatable = false, length = 200)
    private String guardianName;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "acknowledgements", nullable = false, updatable = false, columnDefinition = "jsonb")
    private List<Acknowledgement> acknowledgements;

    // The wording as signed, blanks filled in (ConsentWording).
    @Column(name = "statement", nullable = false, updatable = false, columnDefinition = "text")
    private String statement;

    @Column(name = "health_worker_user_id", nullable = false, updatable = false)
    private UUID healthWorkerUserId;

    @Column(name = "signed_at", nullable = false, updatable = false)
    private Instant signedAt;

    protected ConsentForm() {
    }

    public ConsentForm(UUID visitId, UUID patientId, UUID facilityId, Decision decision, String procedureDescription,
                       Signer signedBy, String guardianName, List<Acknowledgement> acknowledgements,
                       String statement, UUID healthWorkerUserId, Instant signedAt) {
        this.visitId = visitId;
        this.patientId = patientId;
        this.facilityId = facilityId;
        this.decision = decision;
        this.procedureDescription = procedureDescription;
        this.signedBy = signedBy;
        this.guardianName = guardianName;
        this.acknowledgements = acknowledgements;
        this.healthWorkerUserId = healthWorkerUserId;
        this.signedAt = signedAt;
        this.statement = statement;
    }

    public String getStatement() {
        return statement;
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

    public UUID getFacilityId() {
        return facilityId;
    }

    public Decision getDecision() {
        return decision;
    }

    public String getProcedureDescription() {
        return procedureDescription;
    }

    public Signer getSignedBy() {
        return signedBy;
    }

    public String getGuardianName() {
        return guardianName;
    }

    public List<Acknowledgement> getAcknowledgements() {
        return acknowledgements;
    }

    public UUID getHealthWorkerUserId() {
        return healthWorkerUserId;
    }

    public Instant getSignedAt() {
        return signedAt;
    }
}
