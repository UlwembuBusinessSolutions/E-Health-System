package co.ehealth.platform.pharmacy.demander;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

// Tshwane's "Requires Cost Center / Account" for one clinic. A clinic without
// a row requires one.
@Entity
@Table(name = "pharmacy_clinic_account_settings")
public class ClinicAccountSetting {

    @Id
    @Column(name = "facility_id")
    private UUID facilityId;

    @Column(name = "requires_cost_centre", nullable = false)
    private boolean requiresCostCentre;

    @Column(name = "updated_by", nullable = false)
    private UUID updatedBy;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected ClinicAccountSetting() {
    }

    public ClinicAccountSetting(UUID facilityId) {
        this.facilityId = facilityId;
        this.requiresCostCentre = true;
    }

    public void setRequiresCostCentre(boolean requires, UUID by, Instant at) {
        this.requiresCostCentre = requires;
        this.updatedBy = by;
        this.updatedAt = at;
    }

    public UUID getFacilityId() {
        return facilityId;
    }

    public boolean isRequiresCostCentre() {
        return requiresCostCentre;
    }
}
