package co.ehealth.platform.pharmacy.supplier;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

// A contact person at a supplier, beside the main contact on the supplier.
@Entity
@Table(name = "pharmacy_supplier_contacts")
public class SupplierContact {

    @Id
    @GeneratedValue
    private UUID id;

    @Column(name = "supplier_id", nullable = false)
    private UUID supplierId;

    @Column(name = "first_name", nullable = false, length = 100)
    private String firstName;

    @Column(name = "last_name", nullable = false, length = 100)
    private String lastName;

    @Column(length = 10)
    private String initials;

    @Column(length = 100)
    private String position;

    @Column(name = "cell_phone", length = 30)
    private String cellPhone;

    @Column(nullable = false, length = 200)
    private String email;

    @Column(nullable = false, length = 30)
    private String phone;

    @Column(length = 30)
    private String fax;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected SupplierContact() {
    }

    public SupplierContact(UUID supplierId, SupplierContactDetails details, Instant now) {
        this.supplierId = supplierId;
        this.createdAt = now;
        apply(details, now);
    }

    public void apply(SupplierContactDetails d, Instant now) {
        this.firstName = d.firstName();
        this.lastName = d.lastName();
        this.initials = d.initials();
        this.position = d.position();
        this.cellPhone = d.cellPhone();
        this.email = d.email();
        this.phone = d.phone();
        this.fax = d.fax();
        this.updatedAt = now;
    }

    public SupplierContactDetails details() {
        return new SupplierContactDetails(firstName, lastName, initials, position, cellPhone, email, phone, fax);
    }

    public UUID getId() {
        return id;
    }

    public UUID getSupplierId() {
        return supplierId;
    }

    public String fullName() {
        return firstName + " " + lastName;
    }
}
