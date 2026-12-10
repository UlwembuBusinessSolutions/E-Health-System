package co.ehealth.platform.pharmacy.stock;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.util.UUID;

@Entity
@Table(name = "pharmacy_stock_transfer_lines")
public class PharmacyStockTransferLine {

    @Id
    @GeneratedValue
    private UUID id;

    @Column(name = "transfer_id", nullable = false)
    private UUID transferId;

    @Column(name = "product_id", nullable = false)
    private UUID productId;

    @Column(name = "requested_quantity", nullable = false)
    private int requestedQuantity;

    protected PharmacyStockTransferLine() {
    }

    public PharmacyStockTransferLine(UUID transferId, UUID productId, int requestedQuantity) {
        this.transferId = transferId;
        this.productId = productId;
        this.requestedQuantity = requestedQuantity;
    }

    public UUID getId() { return id; }
    public UUID getTransferId() { return transferId; }
    public UUID getProductId() { return productId; }
    public int getRequestedQuantity() { return requestedQuantity; }
}
