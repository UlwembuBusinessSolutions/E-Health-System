package co.ehealth.platform.facility;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.util.UUID;

// Originally minimal by design — full CRUD was deferred to Backend 1 per
// the Phase 1 dev brief's ownership split, and this entity only needed
// enough for staff creation to reference a facility_id. SADM-US-006 (Add a
// clinic to a tenant) added the platform-operator create path; suspend/
// remove (SADM-US-007/008) still aren't built.
@Entity
@Table(name = "facilities")
public class Facility {

    @Id
    @GeneratedValue
    private UUID id;

    @Column(nullable = false, length = 200)
    private String name;

    @Column(nullable = false, unique = true, length = 20)
    private String code;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private FacilityType type;

    @Column(length = 300)
    private String address;

    @Column(length = 20)
    private String phone;

    @Column(name = "operating_hours", length = 200)
    private String operatingHours;

    @Column(nullable = false, length = 50)
    private String timezone = "Africa/Johannesburg";

    @Column(nullable = false)
    private boolean active = true;

    @Column(name = "daily_appointment_limit")
    private Integer dailyAppointmentLimit;

    // Where this facility's patients are dispensed: null means here, at its
    // own pharmacy or medicine room; otherwise the facility that dispenses for it.
    @Column(name = "dispensing_facility_id")
    private UUID dispensingFacilityId;

    public Integer getDailyAppointmentLimit() { return dailyAppointmentLimit; }
    public UUID getDispensingFacilityId() { return dispensingFacilityId; }
    void dispenseAt(UUID facilityId) { this.dispensingFacilityId = facilityId; }
    public void setDailyAppointmentLimit(Integer limit) { this.dailyAppointmentLimit = limit; }

    protected Facility() {
    }

    public Facility(String name, String code, FacilityType type) {
        this.name = name;
        this.code = code;
        this.type = type;
    }

    public void setAddress(String address) {
        this.address = address;
    }

    public void updateDetails(String name, String code, FacilityType type) {
        this.name = name;
        this.code = code;
        this.type = type;
    }

    public void setPhone(String phone) {
        this.phone = phone;
    }

    public void setOperatingHours(String operatingHours) {
        this.operatingHours = operatingHours;
    }

    public UUID getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getCode() {
        return code;
    }

    public FacilityType getType() {
        return type;
    }

    public String getAddress() {
        return address;
    }

    public String getPhone() {
        return phone;
    }

    public String getOperatingHours() {
        return operatingHours;
    }

    public String getTimezone() {
        return timezone;
    }

    public boolean isActive() {
        return active;
    }
}
