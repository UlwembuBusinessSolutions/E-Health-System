package co.ehealth.platform.pharmacy;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

// One row per dispensed prescription ITEM — prescriptionItemId is unique
// because once dispensed, an item is terminal and can never be dispensed a
// second time (PrescriptionItem's own why-note).
@Entity
@Table(name = "dispensing_records")
public class DispensingRecord {

    @Id
    @GeneratedValue
    private UUID id;

    @Column(name = "prescription_item_id", nullable = false, unique = true)
    private UUID prescriptionItemId;

    @Column(name = "dispensed_by_user_id", nullable = false)
    private UUID dispensedByUserId;

    @Column(name = "dispensed_at", nullable = false)
    private Instant dispensedAt;

    @Column(name = "dispensed_by_name", nullable = false, length = 200)
    private String dispensedByName;

    @Column(name = "dispensed_by_role", length = 100)
    private String dispensedByRole;

    @Column(name = "dispensed_by_sapc_number", length = 30)
    private String dispensedBySapcNumber;

    protected DispensingRecord() {
    }

    public DispensingRecord(UUID prescriptionItemId, UUID dispensedByUserId, Instant dispensedAt) {
        this(prescriptionItemId, dispensedByUserId, dispensedAt, "Unknown", null, null);
    }

    public DispensingRecord(UUID prescriptionItemId, UUID dispensedByUserId, Instant dispensedAt,
                            String dispensedByName, String dispensedByRole, String dispensedBySapcNumber) {
        this.prescriptionItemId = prescriptionItemId;
        this.dispensedByUserId = dispensedByUserId;
        this.dispensedAt = dispensedAt;
        this.dispensedByName = dispensedByName;
        this.dispensedByRole = dispensedByRole;
        this.dispensedBySapcNumber = dispensedBySapcNumber;
    }

    public UUID getId() {
        return id;
    }

    public UUID getPrescriptionItemId() {
        return prescriptionItemId;
    }

    public UUID getDispensedByUserId() {
        return dispensedByUserId;
    }

    public Instant getDispensedAt() {
        return dispensedAt;
    }

    public String getDispensedByName() { return dispensedByName; }
    public String getDispensedByRole() { return dispensedByRole; }
    public String getDispensedBySapcNumber() { return dispensedBySapcNumber; }
}
