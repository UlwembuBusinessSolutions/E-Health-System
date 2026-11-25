package co.ehealth.platform.pharmacy.supplier;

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
import jakarta.persistence.MapKeyColumn;
import jakarta.persistence.MapKeyEnumerated;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

// A company the pharmacy buys stock from. Never deleted: receipts reference
// it, so a supplier that is no longer used is archived (shown as Inactive),
// and one that turned out to be a duplicate is merged into the real one
// (mergedIntoId keeps that trail). The Tshwane-style details (clinic, code,
// type, main contact, addresses, banking, notes) are blank on suppliers
// added before they existed.
@Entity
@Table(name = "pharmacy_suppliers")
public class PharmacySupplier {

    @Id
    @GeneratedValue
    private UUID id;

    @Column(nullable = false, length = 200)
    private String name;

    @Column(name = "name_key", nullable = false, length = 200)
    private String nameKey;

    @Column(length = 50)
    private String phone;

    @Column(length = 200)
    private String email;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private SupplierStatus status;

    @Column(name = "merged_into_id")
    private UUID mergedIntoId;

    @Column(name = "facility_id")
    private UUID facilityId;

    @Column(length = 30)
    private String code;

    @Column(name = "short_name", length = 30)
    private String shortName;

    @Enumerated(EnumType.STRING)
    @Column(name = "supplier_type", length = 20)
    private SupplierType type;

    @Column(name = "contact_name", length = 150)
    private String contactName;

    @Column(length = 30)
    private String fax;

    @Column(name = "bank_name", length = 100)
    private String bankName;

    @Column(name = "bank_branch", length = 20)
    private String bankBranch;

    @Column(name = "bank_account_number", length = 30)
    private String bankAccountNumber;

    @Column(name = "bank_account_type", length = 50)
    private String bankAccountType;

    @Column(name = "edi_enabled", nullable = false)
    private boolean ediEnabled;

    @Column(length = 2000)
    private String notes;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "pharmacy_supplier_addresses", joinColumns = @JoinColumn(name = "supplier_id"))
    @MapKeyEnumerated(EnumType.STRING)
    @MapKeyColumn(name = "kind", length = 10)
    private Map<AddressKind, SupplierAddress> addresses = new HashMap<>();

    @Version
    private long version;

    @Column(name = "created_by", nullable = false)
    private UUID createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at")
    private Instant updatedAt;

    protected PharmacySupplier() {
    }

    // A bare supplier (name and contact only), as test data and older
    // records have them.
    public PharmacySupplier(String name, String phone, String email, UUID createdBy, Instant createdAt) {
        this.name = name;
        this.nameKey = SupplierNameKey.of(name);
        this.phone = phone;
        this.email = email;
        this.status = SupplierStatus.ACTIVE;
        this.createdBy = createdBy;
        this.createdAt = createdAt;
    }

    public PharmacySupplier(SupplierDetails details, UUID createdBy, Instant createdAt) {
        this.status = SupplierStatus.ACTIVE;
        this.createdBy = createdBy;
        this.createdAt = createdAt;
        apply(details, null);
    }

    // Replaces every detail with the (already checked) ones given.
    public void apply(SupplierDetails details, Instant updatedAt) {
        this.facilityId = details.facilityId();
        this.name = details.name();
        this.nameKey = SupplierNameKey.of(details.name());
        this.shortName = details.shortName();
        this.code = details.code();
        this.type = details.type();
        this.contactName = details.contactName();
        this.phone = details.phone();
        this.email = details.email();
        this.fax = details.fax();
        this.bankName = details.bankName();
        this.bankBranch = details.bankBranch();
        this.bankAccountNumber = details.bankAccountNumber();
        this.bankAccountType = details.bankAccountType();
        this.ediEnabled = details.ediEnabled();
        this.notes = details.notes();
        for (AddressKind kind : AddressKind.values()) {
            SupplierDetails.Address address = details.address(kind);
            if (address.isBlank()) {
                addresses.remove(kind);
            } else {
                addresses.put(kind, new SupplierAddress(address));
            }
        }
        this.updatedAt = updatedAt;
    }

    public SupplierDetails details() {
        Map<AddressKind, SupplierDetails.Address> byKind = new EnumMap<>(AddressKind.class);
        addresses.forEach((kind, address) -> byKind.put(kind, address.toAddress()));
        return new SupplierDetails(facilityId, name, shortName, code, type, contactName, phone, email, fax,
                byKind.getOrDefault(AddressKind.GENERAL, SupplierDetails.Address.BLANK),
                byKind.getOrDefault(AddressKind.PHYSICAL, SupplierDetails.Address.BLANK),
                byKind.getOrDefault(AddressKind.PAYMENT, SupplierDetails.Address.BLANK),
                bankName, bankBranch, bankAccountNumber, bankAccountType, ediEnabled, notes);
    }

    public void archive(Instant updatedAt) {
        this.status = SupplierStatus.ARCHIVED;
        this.updatedAt = updatedAt;
    }

    public void reactivate(Instant updatedAt) {
        this.status = SupplierStatus.ACTIVE;
        this.updatedAt = updatedAt;
    }

    public void archiveAsMergedInto(UUID targetSupplierId, Instant updatedAt) {
        archive(updatedAt);
        this.mergedIntoId = targetSupplierId;
    }

    public boolean isActive() {
        return status == SupplierStatus.ACTIVE;
    }

    public boolean wasMerged() {
        return mergedIntoId != null;
    }

    public UUID getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getNameKey() {
        return nameKey;
    }

    public String getPhone() {
        return phone;
    }

    public String getEmail() {
        return email;
    }

    public SupplierStatus getStatus() {
        return status;
    }

    public UUID getMergedIntoId() {
        return mergedIntoId;
    }

    public UUID getFacilityId() {
        return facilityId;
    }

    public String getCode() {
        return code;
    }

    public String getShortName() {
        return shortName;
    }

    public SupplierType getType() {
        return type;
    }

    public String getContactName() {
        return contactName;
    }

    public long getVersion() {
        return version;
    }

    public UUID getCreatedBy() {
        return createdBy;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
