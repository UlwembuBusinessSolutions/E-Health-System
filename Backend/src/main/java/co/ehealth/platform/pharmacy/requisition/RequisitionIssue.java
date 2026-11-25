package co.ehealth.platform.pharmacy.requisition;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

// One issue note (ISS-000041): what left the store for a requisition in one
// go, by batch, and the two ledger postings that moved it. Never changed
// after it is written.
@Entity
@Table(name = "pharmacy_requisition_issues")
public class RequisitionIssue {

    @Id
    @GeneratedValue
    private UUID id;

    @Column(nullable = false, length = 20, updatable = false)
    private String number;

    @Column(name = "requisition_id", nullable = false, updatable = false)
    private UUID requisitionId;

    @Column(name = "store_location_id", nullable = false, updatable = false)
    private UUID storeLocationId;

    @Column(name = "demander_location_id", nullable = false, updatable = false)
    private UUID demanderLocationId;

    @Column(name = "issued_by", nullable = false, updatable = false)
    private UUID issuedBy;

    @Column(name = "issued_by_name", nullable = false, updatable = false, length = 200)
    private String issuedByName;

    @Column(name = "issued_at", nullable = false, updatable = false)
    private Instant issuedAt;

    @Column(name = "collected_by", length = 200, updatable = false)
    private String collectedBy;

    @Column(nullable = false, precision = 14, scale = 2, updatable = false)
    private BigDecimal value;

    @Column(name = "dispatch_transaction_id", nullable = false, updatable = false)
    private UUID dispatchTransactionId;

    @Column(name = "receipt_transaction_id", nullable = false, updatable = false)
    private UUID receiptTransactionId;

    @Column(name = "idempotency_key", nullable = false, updatable = false, length = 128)
    private String idempotencyKey;

    @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true)
    @JoinColumn(name = "issue_id", nullable = false, updatable = false)
    private List<RequisitionIssueLine> lines = new ArrayList<>();

    protected RequisitionIssue() {
    }

    public RequisitionIssue(String number, UUID requisitionId, UUID storeLocationId, UUID demanderLocationId,
                            Requisition.Person issuer, Instant issuedAt, String collectedBy,
                            UUID dispatchTransactionId, UUID receiptTransactionId, String idempotencyKey,
                            List<RequisitionIssueLine> lines) {
        this.number = number;
        this.requisitionId = requisitionId;
        this.storeLocationId = storeLocationId;
        this.demanderLocationId = demanderLocationId;
        this.issuedBy = issuer.id();
        this.issuedByName = issuer.name();
        this.issuedAt = issuedAt;
        this.collectedBy = collectedBy;
        this.dispatchTransactionId = dispatchTransactionId;
        this.receiptTransactionId = receiptTransactionId;
        this.idempotencyKey = idempotencyKey;
        this.lines.addAll(lines);
        this.value = lines.stream().map(RequisitionIssueLine::value).reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);
    }

    public UUID getId() {
        return id;
    }

    public String getNumber() {
        return number;
    }

    public UUID getRequisitionId() {
        return requisitionId;
    }

    public UUID getStoreLocationId() {
        return storeLocationId;
    }

    public String getIssuedByName() {
        return issuedByName;
    }

    public Instant getIssuedAt() {
        return issuedAt;
    }

    public String getCollectedBy() {
        return collectedBy;
    }

    public BigDecimal getValue() {
        return value;
    }

    public List<RequisitionIssueLine> getLines() {
        return Collections.unmodifiableList(lines);
    }
}
