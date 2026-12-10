package co.ehealth.platform.pharmacy.stock;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.util.UUID;

@Entity
@Table(name = "pharmacy_stock_transfer_allocations")
public class PharmacyStockTransferAllocation {

    @Id
    @GeneratedValue
    private UUID id;

    @Column(name = "transfer_line_id", nullable = false)
    private UUID transferLineId;

    @Column(name = "batch_id", nullable = false)
    private UUID batchId;

    @Column(name = "dispatched_quantity", nullable = false)
    private int dispatchedQuantity;

    @Column(name = "received_quantity")
    private Integer receivedQuantity;

    @Column(name = "damaged_quantity")
    private Integer damagedQuantity;

    @Column(name = "variance_note", length = 500)
    private String varianceNote;

    protected PharmacyStockTransferAllocation() {
    }

    public PharmacyStockTransferAllocation(UUID transferLineId, UUID batchId, int dispatchedQuantity) {
        this.transferLineId = transferLineId;
        this.batchId = batchId;
        this.dispatchedQuantity = dispatchedQuantity;
    }

    public void recordReceipt(int receivedQuantity, int damagedQuantity, String varianceNote) {
        this.receivedQuantity = receivedQuantity;
        this.damagedQuantity = damagedQuantity;
        this.varianceNote = varianceNote;
    }

    public UUID getId() { return id; }
    public UUID getTransferLineId() { return transferLineId; }
    public UUID getBatchId() { return batchId; }
    public int getDispatchedQuantity() { return dispatchedQuantity; }
    public Integer getReceivedQuantity() { return receivedQuantity; }
    public Integer getDamagedQuantity() { return damagedQuantity; }
    public String getVarianceNote() { return varianceNote; }
}
