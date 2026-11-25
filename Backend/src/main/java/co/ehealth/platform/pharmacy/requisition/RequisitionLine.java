package co.ehealth.platform.pharmacy.requisition;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.util.UUID;

// One product on a requisition: what the demander asked for, what the
// approver allowed (0 = not approved, kept so the ward sees why) and how much
// has been issued so far. Changed only through Requisition.
@Entity
@Table(name = "pharmacy_requisition_lines")
public class RequisitionLine {

    @Id
    @GeneratedValue
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "requisition_id")
    private Requisition requisition;

    @Column(name = "line_no", nullable = false)
    private int lineNo;

    @Column(name = "product_id", nullable = false)
    private UUID productId;

    @Column(name = "requested_quantity", nullable = false)
    private int requestedQuantity;

    @Column(name = "approved_quantity")
    private Integer approvedQuantity;

    @Column(name = "issued_quantity", nullable = false)
    private int issuedQuantity;

    @Column(name = "closed_quantity", nullable = false)
    private int closedQuantity;

    @Column(name = "unit_cost", nullable = false, precision = 14, scale = 4)
    private BigDecimal unitCost;

    @Column(length = 300)
    private String reason;

    @Column(name = "approver_note", length = 300)
    private String approverNote;

    protected RequisitionLine() {
    }

    RequisitionLine(Requisition requisition, int lineNo, UUID productId, int requestedQuantity, BigDecimal unitCost,
                    String reason) {
        this.requisition = requisition;
        this.lineNo = lineNo;
        this.productId = productId;
        this.requestedQuantity = requestedQuantity;
        this.unitCost = unitCost;
        this.reason = reason;
    }

    void rewrite(int newLineNo, int newQuantity, BigDecimal newUnitCost, String newReason) {
        this.lineNo = newLineNo;
        this.requestedQuantity = newQuantity;
        this.unitCost = newUnitCost;
        this.reason = newReason;
    }

    void approve(int quantity, String note) {
        this.approvedQuantity = quantity;
        this.approverNote = note;
    }

    void recordIssued(int quantity) {
        this.issuedQuantity += quantity;
    }

    /** What is still owed will never be issued. */
    void closeRest() {
        this.closedQuantity += outstanding();
    }

    /** What is approved and neither issued nor closed. */
    public int outstanding() {
        return approvedQuantity == null ? 0 : approvedQuantity - issuedQuantity - closedQuantity;
    }

    public BigDecimal requestedValue() {
        return unitCost.multiply(BigDecimal.valueOf(requestedQuantity));
    }

    /** The approved value once decided; until then what was asked for. */
    public BigDecimal value() {
        return unitCost.multiply(BigDecimal.valueOf(approvedQuantity == null ? requestedQuantity : approvedQuantity));
    }

    public UUID getId() {
        return id;
    }

    public int getLineNo() {
        return lineNo;
    }

    public UUID getProductId() {
        return productId;
    }

    public int getRequestedQuantity() {
        return requestedQuantity;
    }

    public Integer getApprovedQuantity() {
        return approvedQuantity;
    }

    public int getIssuedQuantity() {
        return issuedQuantity;
    }

    public int getClosedQuantity() {
        return closedQuantity;
    }

    public BigDecimal getUnitCost() {
        return unitCost;
    }

    public String getReason() {
        return reason;
    }

    public String getApproverNote() {
        return approverNote;
    }
}
