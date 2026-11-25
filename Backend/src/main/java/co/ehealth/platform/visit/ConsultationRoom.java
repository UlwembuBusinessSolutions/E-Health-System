package co.ehealth.platform.visit;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

// A consultation room at a clinic or hospital (Settings -> Consultation
// rooms, V72). A patient Add New Visit sends straight to consultation is
// given one. Switched off rather than deleted, so visits keep their room.
@Entity
@Table(name = "consultation_rooms")
public class ConsultationRoom {

    @Id
    @GeneratedValue
    private UUID id;

    @Column(name = "facility_id", nullable = false, updatable = false)
    private UUID facilityId;

    @Column(name = "name", nullable = false, length = 80)
    private String name;

    @Column(name = "description", length = 200)
    private String description;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    @Column(name = "active", nullable = false)
    private boolean active;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected ConsultationRoom() {
    }

    public ConsultationRoom(UUID facilityId, String name, String description, int sortOrder, Instant now) {
        this.facilityId = facilityId;
        this.name = name;
        this.description = description;
        this.sortOrder = sortOrder;
        this.active = true;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void update(String name, String description, int sortOrder, boolean active, Instant now) {
        this.name = name;
        this.description = description;
        this.sortOrder = sortOrder;
        this.active = active;
        this.updatedAt = now;
    }

    public UUID getId() {
        return id;
    }

    public UUID getFacilityId() {
        return facilityId;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public int getSortOrder() {
        return sortOrder;
    }

    public boolean isActive() {
        return active;
    }
}
