package co.ehealth.platform.pharmacy.demander;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;

import java.io.Serializable;
import java.time.Instant;
import java.util.UUID;

// A product a demander may requisition (one of its authorised items), with
// the demander's own min and max.
@Entity
@Table(name = "pharmacy_demander_products")
@IdClass(DemanderProduct.Key.class)
public class DemanderProduct {

    public record Key(UUID demanderId, UUID productId) implements Serializable {
    }

    @Id
    @Column(name = "demander_id")
    private UUID demanderId;

    @Id
    @Column(name = "product_id")
    private UUID productId;

    @Column(name = "min_quantity")
    private Integer minQuantity;

    @Column(name = "max_quantity")
    private Integer maxQuantity;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected DemanderProduct() {
    }

    public DemanderProduct(UUID demanderId, UUID productId, Instant now) {
        this.demanderId = demanderId;
        this.productId = productId;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void setLevels(Integer min, Integer max, Instant now) {
        this.minQuantity = min;
        this.maxQuantity = max;
        this.updatedAt = now;
    }

    public UUID getProductId() {
        return productId;
    }

    public Integer getMinQuantity() {
        return minQuantity;
    }

    public Integer getMaxQuantity() {
        return maxQuantity;
    }
}
