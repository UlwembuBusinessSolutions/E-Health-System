package co.ehealth.platform.pharmacy.supplier;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

// A clinic's default supplier (one per clinic).
@Entity
@Table(name = "pharmacy_default_suppliers")
public class DefaultSupplier {

    @Id
    @Column(name = "facility_id")
    private UUID facilityId;

    @Column(name = "supplier_id", nullable = false)
    private UUID supplierId;

    @Column(name = "set_by", nullable = false)
    private UUID setBy;

    @Column(name = "set_at", nullable = false)
    private Instant setAt;

    protected DefaultSupplier() {
    }

    public DefaultSupplier(UUID facilityId, UUID supplierId, UUID setBy, Instant setAt) {
        this.facilityId = facilityId;
        this.supplierId = supplierId;
        this.setBy = setBy;
        this.setAt = setAt;
    }

    public void replace(UUID supplierId, UUID setBy, Instant setAt) {
        this.supplierId = supplierId;
        this.setBy = setBy;
        this.setAt = setAt;
    }

    public UUID getFacilityId() {
        return facilityId;
    }

    public UUID getSupplierId() {
        return supplierId;
    }
}
