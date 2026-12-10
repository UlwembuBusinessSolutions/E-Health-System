package co.ehealth.platform.pharmacy.stock;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "pharmacy_stock_transfers")
public class PharmacyStockTransfer {

    @Id
    @GeneratedValue
    private UUID id;

    @Column(name = "transfer_number", nullable = false, unique = true, length = 40)
    private String transferNumber;

    @Column(name = "source_facility_id", nullable = false)
    private UUID sourceFacilityId;

    @Column(name = "destination_facility_id", nullable = false)
    private UUID destinationFacilityId;

    @Column(nullable = false, length = 500)
    private String reason;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private StockTransferStatus status;

    @Column(name = "initiated_by", nullable = false)
    private UUID initiatedBy;

    @Column(name = "initiated_by_name", nullable = false, length = 200)
    private String initiatedByName;

    @Column(name = "initiated_at", nullable = false, updatable = false)
    private Instant initiatedAt;

    @Column(name = "approved_by")
    private UUID approvedBy;

    @Column(name = "approved_by_name", length = 200)
    private String approvedByName;

    @Column(name = "approved_at")
    private Instant approvedAt;

    @Column(name = "dispatch_transaction_id")
    private UUID dispatchTransactionId;

    @Column(name = "received_by")
    private UUID receivedBy;

    @Column(name = "received_by_name", length = 200)
    private String receivedByName;

    @Column(name = "received_at")
    private Instant receivedAt;

    @Column(name = "receipt_transaction_id")
    private UUID receiptTransactionId;

    @Column(name = "damage_transaction_id")
    private UUID damageTransactionId;

    protected PharmacyStockTransfer() {
    }

    public PharmacyStockTransfer(String transferNumber, UUID sourceFacilityId, UUID destinationFacilityId,
                                 String reason, UUID initiatedBy, String initiatedByName, Instant initiatedAt) {
        this.transferNumber = transferNumber;
        this.sourceFacilityId = sourceFacilityId;
        this.destinationFacilityId = destinationFacilityId;
        this.reason = reason;
        this.status = StockTransferStatus.PENDING_APPROVAL;
        this.initiatedBy = initiatedBy;
        this.initiatedByName = initiatedByName;
        this.initiatedAt = initiatedAt;
    }

    public void approve(UUID userId, String userName, Instant at, UUID dispatchTransactionId) {
        this.status = StockTransferStatus.IN_TRANSIT;
        this.approvedBy = userId;
        this.approvedByName = userName;
        this.approvedAt = at;
        this.dispatchTransactionId = dispatchTransactionId;
    }

    public void receive(UUID userId, String userName, Instant at, UUID receiptTransactionId,
                        UUID damageTransactionId) {
        this.status = StockTransferStatus.RECEIVED;
        this.receivedBy = userId;
        this.receivedByName = userName;
        this.receivedAt = at;
        this.receiptTransactionId = receiptTransactionId;
        this.damageTransactionId = damageTransactionId;
    }

    public UUID getId() { return id; }
    public String getTransferNumber() { return transferNumber; }
    public UUID getSourceFacilityId() { return sourceFacilityId; }
    public UUID getDestinationFacilityId() { return destinationFacilityId; }
    public String getReason() { return reason; }
    public StockTransferStatus getStatus() { return status; }
    public UUID getInitiatedBy() { return initiatedBy; }
    public String getInitiatedByName() { return initiatedByName; }
    public Instant getInitiatedAt() { return initiatedAt; }
    public UUID getApprovedBy() { return approvedBy; }
    public String getApprovedByName() { return approvedByName; }
    public Instant getApprovedAt() { return approvedAt; }
    public UUID getDispatchTransactionId() { return dispatchTransactionId; }
    public UUID getReceivedBy() { return receivedBy; }
    public String getReceivedByName() { return receivedByName; }
    public Instant getReceivedAt() { return receivedAt; }
    public UUID getReceiptTransactionId() { return receiptTransactionId; }
    public UUID getDamageTransactionId() { return damageTransactionId; }
}
