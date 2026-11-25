package co.ehealth.platform.pharmacy.purchasing;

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

// One product on an order, bought in packs. The pack cost is copied from the
// catalogue when the line is written, so a later price change doesn't alter
// what was ordered. Units = packs x units per pack (pack_size).
@Entity
@Table(name = "pharmacy_purchase_order_lines")
public class PurchaseOrderLine {

    @Id
    @GeneratedValue
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "purchase_order_id", nullable = false, updatable = false)
    private PurchaseOrder order;

    @Column(name = "line_no", nullable = false)
    private int lineNo;

    @Column(name = "product_id", nullable = false, updatable = false)
    private UUID productId;

    @Column(nullable = false)
    private int packs;

    @Column(name = "pack_size", nullable = false)
    private int packSize;

    @Column(nullable = false)
    private int quantity;

    @Column(name = "pack_cost", nullable = false, precision = 14, scale = 2)
    private BigDecimal packCost;

    @Column(name = "above_max_reason", length = 300)
    private String aboveMaxReason;

    @Column(name = "approved_packs")
    private Integer approvedPacks;

    @Column(name = "received_units", nullable = false)
    private int receivedUnits;

    protected PurchaseOrderLine() {
    }

    PurchaseOrderLine(PurchaseOrder order, int lineNo, PurchaseOrder.LineInput input) {
        this.order = order;
        this.productId = input.productId();
        rewrite(lineNo, input);
    }

    void rewrite(int lineNo, PurchaseOrder.LineInput input) {
        this.lineNo = lineNo;
        this.packs = input.packs();
        this.packSize = input.unitsPerPack();
        this.quantity = input.packs() * input.unitsPerPack();
        this.packCost = input.packCost();
        this.aboveMaxReason = input.aboveMaxReason();
    }

    void approve(int packs) {
        this.approvedPacks = packs;
    }

    /** The packs that count: approved once decided, otherwise as ordered. */
    public int effectivePacks() {
        return approvedPacks == null ? packs : approvedPacks;
    }

    public int effectiveUnits() {
        return effectivePacks() * packSize;
    }

    public BigDecimal value() {
        return packCost.multiply(BigDecimal.valueOf(effectivePacks()));
    }

    /** Whole packs the supplier still owes: approved less received (GRNs receive whole packs). */
    public int outstandingPacks() {
        return Math.max(effectiveUnits() - receivedUnits, 0) / packSize;
    }

    public int receivedPacks() {
        return receivedUnits / packSize;
    }

    public boolean isFullyReceived() {
        return receivedUnits >= effectiveUnits();
    }

    void receive(int units) {
        receivedUnits += units;
    }

    /** A GRN was reversed: what it brought in is owed again. Never below nothing. */
    void unreceive(int units) {
        receivedUnits = Math.max(0, receivedUnits - units);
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

    public int getPacks() {
        return packs;
    }

    public int getPackSize() {
        return packSize;
    }

    public int getQuantity() {
        return quantity;
    }

    public BigDecimal getPackCost() {
        return packCost;
    }

    public String getAboveMaxReason() {
        return aboveMaxReason;
    }

    public Integer getApprovedPacks() {
        return approvedPacks;
    }

    public int getReceivedUnits() {
        return receivedUnits;
    }
}
