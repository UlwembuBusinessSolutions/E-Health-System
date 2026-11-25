package co.ehealth.platform.pharmacy.requisition;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.util.UUID;

// One batch's share of a line on an issue note.
@Entity
@Table(name = "pharmacy_requisition_issue_lines")
public class RequisitionIssueLine {

    @Id
    @GeneratedValue
    private UUID id;

    @Column(name = "requisition_line_id", nullable = false, updatable = false)
    private UUID requisitionLineId;

    @Column(name = "product_id", nullable = false, updatable = false)
    private UUID productId;

    @Column(name = "batch_id", nullable = false, updatable = false)
    private UUID batchId;

    @Column(nullable = false, updatable = false)
    private int quantity;

    @Column(name = "unit_cost", nullable = false, precision = 14, scale = 4, updatable = false)
    private BigDecimal unitCost;

    protected RequisitionIssueLine() {
    }

    public RequisitionIssueLine(UUID requisitionLineId, UUID productId, UUID batchId, int quantity,
                                BigDecimal unitCost) {
        this.requisitionLineId = requisitionLineId;
        this.productId = productId;
        this.batchId = batchId;
        this.quantity = quantity;
        this.unitCost = unitCost;
    }

    public BigDecimal value() {
        return unitCost.multiply(BigDecimal.valueOf(quantity));
    }

    public UUID getRequisitionLineId() {
        return requisitionLineId;
    }

    public UUID getProductId() {
        return productId;
    }

    public UUID getBatchId() {
        return batchId;
    }

    public int getQuantity() {
        return quantity;
    }
}
