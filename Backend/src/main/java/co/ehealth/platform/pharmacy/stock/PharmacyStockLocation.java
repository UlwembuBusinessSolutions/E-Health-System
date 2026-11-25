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

// Where stock sits within a facility. Each facility has a "Main" store,
// created on first use (PharmacyStockLocationService). Each demander that has
// had stock issued to it has its own DEMANDER location (V84).
@Entity
@Table(name = "pharmacy_stock_locations")
public class PharmacyStockLocation {

    @Id
    @GeneratedValue
    private UUID id;

    @Column(name = "facility_id", nullable = false)
    private UUID facilityId;

    @Column(nullable = false, length = 20)
    private String code;

    @Column(nullable = false, length = 100)
    private String name;

    @Column(nullable = false)
    private boolean active;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private StockLocationKind kind;

    @Column(name = "demander_id")
    private UUID demanderId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected PharmacyStockLocation() {
    }

    public PharmacyStockLocation(UUID facilityId, String code, String name, Instant createdAt) {
        this(facilityId, code, name, StockLocationKind.STORE, null, createdAt);
    }

    private PharmacyStockLocation(UUID facilityId, String code, String name, StockLocationKind kind,
                                  UUID demanderId, Instant createdAt) {
        this.facilityId = facilityId;
        this.code = code;
        this.name = name;
        this.kind = kind;
        this.demanderId = demanderId;
        this.active = true;
        this.createdAt = createdAt;
    }

    public static PharmacyStockLocation forDemander(UUID facilityId, UUID demanderId, String code, String name,
                                                    Instant createdAt) {
        return new PharmacyStockLocation(facilityId, code, name, StockLocationKind.DEMANDER, demanderId, createdAt);
    }

    /** Keeps a demander location's name in step with the demander it belongs to. */
    public void rename(String newName) {
        this.name = newName;
    }

    public UUID getId() {
        return id;
    }

    public UUID getFacilityId() {
        return facilityId;
    }

    public String getCode() {
        return code;
    }

    public String getName() {
        return name;
    }

    public boolean isActive() {
        return active;
    }

    public StockLocationKind getKind() {
        return kind;
    }

    public boolean isStore() {
        return kind == StockLocationKind.STORE;
    }

    public UUID getDemanderId() {
        return demanderId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
