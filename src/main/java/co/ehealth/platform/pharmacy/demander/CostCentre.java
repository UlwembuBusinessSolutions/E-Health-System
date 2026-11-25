package co.ehealth.platform.pharmacy.demander;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

// One of a clinic's cost centre (budget) accounts, which a demander's
// requisitions are charged to.
@Entity
@Table(name = "pharmacy_cost_centres")
public class CostCentre {

    @Id
    @GeneratedValue
    private UUID id;

    @Column(name = "facility_id", nullable = false, updatable = false)
    private UUID facilityId;

    @Column(name = "account_number", nullable = false, length = 30)
    private String accountNumber;

    @Column(nullable = false, length = 150)
    private String name;

    @Column(name = "account_type", length = 50)
    private String accountType;

    @Column(name = "financial_year", length = 20)
    private String financialYear;

    @Column(name = "annual_budget", precision = 14, scale = 2)
    private BigDecimal annualBudget;

    @Column(name = "sub_programme", length = 150)
    private String subProgramme;

    @Column(length = 500)
    private String description;

    @Column(nullable = false)
    private boolean active;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected CostCentre() {
    }

    public CostCentre(UUID facilityId, CostCentreDetails details, Instant now) {
        this.facilityId = facilityId;
        this.active = true;
        this.createdAt = now;
        apply(details, true, now);
    }

    public void apply(CostCentreDetails d, boolean active, Instant now) {
        this.accountNumber = d.accountNumber();
        this.name = d.name();
        this.accountType = d.accountType();
        this.financialYear = d.financialYear();
        this.annualBudget = d.annualBudget();
        this.subProgramme = d.subProgramme();
        this.description = d.description();
        this.active = active;
        this.updatedAt = now;
    }

    public CostCentreDetails details() {
        return new CostCentreDetails(accountNumber, name, accountType, financialYear, annualBudget, subProgramme,
                description);
    }

    public UUID getId() {
        return id;
    }

    public UUID getFacilityId() {
        return facilityId;
    }

    public boolean isActive() {
        return active;
    }
}
