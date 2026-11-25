package co.ehealth.platform.pharmacy.demander;

import co.ehealth.platform.pharmacy.demander.DemanderEnums.Authority;
import co.ehealth.platform.pharmacy.demander.DemanderEnums.RequisitionDay;
import co.ehealth.platform.pharmacy.demander.DemanderEnums.RequisitionFrequency;
import co.ehealth.platform.pharmacy.demander.DemanderEnums.Type;
import co.ehealth.platform.pharmacy.demander.DemanderEnums.UnitType;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import java.util.UUID;

// A ward, outpatient clinic, consultation room or sub-pharmacy that
// requisitions stock from one of its clinic's stores. Switched off rather
// than deleted, so what was issued to it stays traceable.
@Entity
@Table(name = "pharmacy_demanders")
public class Demander {

    @Id
    @GeneratedValue
    private UUID id;

    @Column(name = "facility_id", nullable = false)
    private UUID facilityId;

    @Column(nullable = false, length = 20, updatable = false)
    private String code;

    @Enumerated(EnumType.STRING)
    @Column(name = "unit_type", nullable = false, length = 20)
    private UnitType unitType;

    @Column(nullable = false, length = 200)
    private String name;

    @Column(length = 300)
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(name = "demander_type", length = 30)
    private Type type;

    @Column(name = "account_number", length = 50)
    private String accountNumber;

    @Enumerated(EnumType.STRING)
    @Column(length = 30)
    private Authority authority;

    private Integer level;

    @Column(name = "store_location_id", nullable = false)
    private UUID storeLocationId;

    @Column(name = "bed_count")
    private Integer bedCount;

    @Column(nullable = false)
    private boolean dispensing;

    @Column(name = "use_max", nullable = false)
    private boolean useMax;

    @Column(name = "contact_name", length = 150)
    private String contactName;

    @Column(length = 11)
    private String phone;

    @Column(length = 11)
    private String fax;

    @Column(length = 200)
    private String email;

    @Column(name = "service_beds")
    private Integer serviceBeds;

    @Column(name = "in_patients")
    private Integer inPatients;

    @Column(name = "out_patients")
    private Integer outPatients;

    private Integer population;

    private Integer pp;

    private Integer lt;

    @Column(name = "cost_centre_id")
    private UUID costCentreId;

    @Column(name = "head_user_id")
    private UUID headUserId;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "pharmacy_demander_ip_ranges", joinColumns = @JoinColumn(name = "demander_id"))
    @Column(name = "ip_range", length = 43)
    private java.util.Set<String> ipRanges = new TreeSet<>();

    @Column(name = "restrict_items", nullable = false)
    private boolean restrictItems;

    @Column(name = "allow_urgent", nullable = false)
    private boolean allowUrgent;

    @Column(name = "require_authorisation", nullable = false)
    private boolean requireAuthorisation;

    @Column(name = "transfers_between", nullable = false)
    private boolean transfersBetween;

    @Column(name = "room_stock", nullable = false)
    private boolean roomStock;

    @Enumerated(EnumType.STRING)
    @Column(name = "requisition_frequency", nullable = false, length = 20)
    private RequisitionFrequency requisitionFrequency;

    @Enumerated(EnumType.STRING)
    @Column(name = "requisition_day", nullable = false, length = 10)
    private RequisitionDay requisitionDay;

    @Column(name = "max_requisition_value", nullable = false, precision = 14, scale = 2)
    private BigDecimal maxRequisitionValue;

    @Column(length = 2000)
    private String notes;

    @Column(nullable = false)
    private boolean active;

    @Version
    private long version;

    @Column(name = "created_by", nullable = false, updatable = false)
    private UUID createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Demander() {
    }

    public Demander(String code, DemanderDetails details, UUID createdBy, Instant now) {
        this.code = code;
        this.active = true;
        this.createdBy = createdBy;
        this.createdAt = now;
        apply(details, now);
    }

    // Replaces every detail with the (already checked) ones given.
    public void apply(DemanderDetails d, Instant now) {
        this.facilityId = d.facilityId();
        this.unitType = d.unitType();
        this.name = d.name();
        this.description = d.description();
        this.type = d.type();
        this.accountNumber = d.accountNumber();
        this.authority = d.authority();
        this.level = d.level();
        this.storeLocationId = d.storeLocationId();
        this.bedCount = d.bedCount();
        this.dispensing = d.dispensing();
        this.useMax = d.useMax();
        this.contactName = d.contactName();
        this.phone = d.phone();
        this.fax = d.fax();
        this.email = d.email();
        this.serviceBeds = d.serviceBeds();
        this.inPatients = d.inPatients();
        this.outPatients = d.outPatients();
        this.population = d.population();
        this.pp = d.pp();
        this.lt = d.lt();
        this.costCentreId = d.costCentreId();
        this.headUserId = d.headUserId();
        this.ipRanges.clear();
        this.ipRanges.addAll(d.ipRanges());
        this.restrictItems = d.restrictItems();
        this.allowUrgent = d.allowUrgent();
        this.requireAuthorisation = d.requireAuthorisation();
        this.transfersBetween = d.transfersBetween();
        this.roomStock = d.roomStock();
        this.requisitionFrequency = d.requisitionFrequency();
        this.requisitionDay = d.requisitionDay();
        this.maxRequisitionValue = d.maxRequisitionValue();
        this.notes = d.notes();
        this.updatedAt = now;
    }

    public DemanderDetails details() {
        return new DemanderDetails(facilityId, unitType, name, description, type, accountNumber, authority, level,
                storeLocationId, bedCount, dispensing, useMax, contactName, phone, fax, email, serviceBeds,
                inPatients, outPatients, population, pp, lt, costCentreId, headUserId, new ArrayList<>(ipRanges),
                restrictItems, allowUrgent, requireAuthorisation, transfersBetween, roomStock, requisitionFrequency,
                requisitionDay, maxRequisitionValue, notes);
    }

    public void setActive(boolean active, Instant now) {
        this.active = active;
        this.updatedAt = now;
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

    public long getVersion() {
        return version;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    List<String> ipRangeList() {
        return new ArrayList<>(ipRanges);
    }
}
