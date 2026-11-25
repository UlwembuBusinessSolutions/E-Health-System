package co.ehealth.platform.patientcare;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

// A clinician's signature on a visit's consultation notes (V90): the exact
// version of each sub-form it covers. Never changed or removed.
@Entity
@Table(name = "consultation_signatures")
public class ConsultationSignature {

    @Id
    @GeneratedValue
    private UUID id;

    @Column(name = "visit_id", nullable = false, updatable = false)
    private UUID visitId;

    @Column(name = "signed_by_user_id", nullable = false, updatable = false)
    private UUID signedByUserId;

    @Column(name = "signer_name", nullable = false, updatable = false, length = 200)
    private String signerName;

    @Column(updatable = false, length = 100)
    private String designation;

    @Column(name = "sanc_number", updatable = false, length = 50)
    private String sancNumber;

    @Column(name = "hpcsa_number", updatable = false, length = 50)
    private String hpcsaNumber;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "sections", nullable = false, updatable = false, columnDefinition = "jsonb")
    private List<Map<String, Object>> sections;

    @Column(name = "content_hash", nullable = false, updatable = false, length = 64)
    private String contentHash;

    @Column(name = "signed_at", nullable = false, updatable = false)
    private Instant signedAt;

    protected ConsultationSignature() {
    }

    public ConsultationSignature(UUID visitId, UUID signedByUserId, String signerName, String designation,
                                 String sancNumber, String hpcsaNumber, List<Map<String, Object>> sections,
                                 String contentHash, Instant signedAt) {
        this.visitId = visitId;
        this.signedByUserId = signedByUserId;
        this.signerName = signerName;
        this.designation = designation;
        this.sancNumber = sancNumber;
        this.hpcsaNumber = hpcsaNumber;
        this.sections = sections;
        this.contentHash = contentHash;
        this.signedAt = signedAt;
    }

    // The version of a sub-form this signature covers, or 0 if it doesn't.
    public int signedVersionOf(String sectionCode) {
        return sections.stream().filter(s -> sectionCode.equals(s.get("sectionCode")))
                .map(s -> ((Number) s.get("version")).intValue()).findFirst().orElse(0);
    }

    public UUID getId() {
        return id;
    }

    public UUID getVisitId() {
        return visitId;
    }

    public UUID getSignedByUserId() {
        return signedByUserId;
    }

    public String getSignerName() {
        return signerName;
    }

    public String getDesignation() {
        return designation;
    }

    public String getSancNumber() {
        return sancNumber;
    }

    public String getHpcsaNumber() {
        return hpcsaNumber;
    }

    public List<Map<String, Object>> getSections() {
        return sections;
    }

    public String getContentHash() {
        return contentHash;
    }

    public Instant getSignedAt() {
        return signedAt;
    }
}
