package co.ehealth.platform.pharmacy.catalogue;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

// One clinic's stock profile for one product: its bin location, safety stock
// and the planning numbers. Minimum, maximum and "stocked here" are on the
// clinic's assortment row (PharmacyFacilityProduct), which reordering reads.
@Entity
@Table(name = "pharmacy_facility_stock_profiles")
public class FacilityStockProfile {

    @Id
    @GeneratedValue
    private UUID id;

    @Column(name = "product_id", nullable = false, updatable = false)
    private UUID productId;

    @Column(name = "facility_id", nullable = false, updatable = false)
    private UUID facilityId;

    @Column(name = "bin_location_id")
    private UUID binLocationId;

    @Column(name = "safety_stock")
    private Integer safetyStock;

    @Column(name = "lead_time_days")
    private Integer leadTimeDays;

    @Column(name = "review_period_days")
    private Integer reviewPeriodDays;

    @Column(name = "reorder_point")
    private BigDecimal reorderPoint;

    @Column(name = "safety_factor")
    private BigDecimal safetyFactor;

    @Column(name = "order_cycle_days")
    private Integer orderCycleDays;

    @Column(name = "auto_return", nullable = false)
    private boolean autoReturn;

    @Column(name = "avg_monthly_consumption")
    private BigDecimal avgMonthlyConsumption;

    @Column(name = "std_deviation")
    private BigDecimal stdDeviation;

    @Column(name = "service_level_z")
    private BigDecimal serviceLevelZ;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected FacilityStockProfile() {
    }

    public FacilityStockProfile(UUID productId, UUID facilityId) {
        this.productId = productId;
        this.facilityId = facilityId;
    }

    public void apply(StockProfileFields f, Instant now) {
        this.binLocationId = f.binLocationId();
        this.safetyStock = f.safetyStock();
        this.leadTimeDays = f.leadTimeDays();
        this.reviewPeriodDays = f.reviewPeriodDays();
        this.reorderPoint = f.reorderPoint();
        this.safetyFactor = f.safetyFactor();
        this.orderCycleDays = f.orderCycleDays();
        this.autoReturn = f.autoReturn();
        this.avgMonthlyConsumption = f.avgMonthlyConsumption();
        this.stdDeviation = f.stdDeviation();
        this.serviceLevelZ = f.serviceLevelZ();
        this.updatedAt = now;
    }

    // The whole profile as the editor shows it; the three assortment values
    // come from the clinic's assortment row.
    public StockProfileFields fields(boolean stocked, Integer minimum, Integer maximum) {
        return new StockProfileFields(stocked, binLocationId, minimum, maximum, safetyStock, leadTimeDays,
                reviewPeriodDays, reorderPoint, safetyFactor, orderCycleDays, autoReturn, avgMonthlyConsumption,
                stdDeviation, serviceLevelZ);
    }
}
