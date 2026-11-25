package co.ehealth.platform.pharmacy.catalogue;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

// The catalogue details of one product, kept beside the stock product
// (pharmacy_products) rather than on it: stock, receiving and dispensing
// read the stock product and never need these, and the catalogue can grow
// without touching them. The product's id is this row's id.
@Entity
@Table(name = "pharmacy_product_catalogue")
public class ProductCatalogueEntry {

    @Id
    @Column(name = "product_id")
    private UUID productId;

    @Column(length = 40)
    private String ecn;

    @Column(length = 40)
    private String nsn;

    @Column(name = "financial_code", length = 40)
    private String financialCode;

    @Column(name = "generic_name_id")
    private UUID genericNameId;

    @Column(name = "strength_id")
    private UUID strengthId;

    @Column(name = "trade_name_id")
    private UUID tradeNameId;

    @Column(name = "dosage_form_id")
    private UUID dosageFormId;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "pharmacy_product_extended_properties", joinColumns = @JoinColumn(name = "product_id"))
    @Column(name = "lookup_id")
    private Set<UUID> extendedPropertyIds = new HashSet<>();

    @Column(name = "exclude_generic_in_description", nullable = false)
    private boolean excludeGenericInDescription;

    @Column(name = "pack_size")
    private BigDecimal packSize;

    @Column(name = "pack_type_id")
    private UUID packTypeId;

    private Integer moq;

    @Column(name = "pack_cost")
    private BigDecimal packCost;

    @Column(name = "markup_percent")
    private BigDecimal markupPercent;

    @Column(name = "contract_id")
    private UUID contractId;

    @Column(name = "vat_exempt", nullable = false)
    private boolean vatExempt;

    @Column(name = "break_pack", nullable = false)
    private boolean breakPack;

    @Column(name = "route_id")
    private UUID routeId;

    @Column(name = "direction_id")
    private UUID directionId;

    @Column(name = "administration_unit_id")
    private UUID administrationUnitId;

    private Integer schedule;

    @Column(name = "storage_temperature_id")
    private UUID storageTemperatureId;

    @Column(name = "storage_conditions", length = 200)
    private String storageConditions;

    @Column(nullable = false)
    private boolean injectable;

    @Column(nullable = false)
    private boolean paediatric;

    @Column(nullable = false)
    private boolean pregnancy;

    @Enumerated(EnumType.STRING)
    @Column(name = "product_type", nullable = false, length = 20)
    private ProductType productType;

    @Enumerated(EnumType.STRING)
    @Column(name = "order_type", length = 20)
    private OrderType orderType;

    @Column(name = "atc_code", length = 20)
    private String atcCode;

    @Column(name = "group1_id")
    private UUID group1Id;

    @Column(name = "group2_id")
    private UUID group2Id;

    @Column(name = "category_id")
    private UUID categoryId;

    @Column(name = "restriction_id")
    private UUID restrictionId;

    @Column(name = "formulary_level_id")
    private UUID formularyLevelId;

    @Column(name = "eml_status_id")
    private UUID emlStatusId;

    @Enumerated(EnumType.STRING)
    @Column(length = 1)
    private VenClass ven;

    @Enumerated(EnumType.STRING)
    @Column(length = 1)
    private AbcClass abc;

    @Column(nullable = false)
    private boolean institution;

    @Column(name = "institution_formulary", nullable = false)
    private boolean institutionFormulary;

    @Enumerated(EnumType.STRING)
    @Column(name = "reorder_status", length = 20)
    private ReorderStatus reorderStatus;

    @Column(name = "no_reorder_alerts", nullable = false)
    private boolean noReorderAlerts;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected ProductCatalogueEntry() {
    }

    public ProductCatalogueEntry(UUID productId, CatalogueFields fields, Instant now) {
        this.productId = productId;
        apply(fields, now);
    }

    public void apply(CatalogueFields f, Instant now) {
        this.ecn = blankToNull(f.ecn());
        this.nsn = blankToNull(f.nsn());
        this.financialCode = blankToNull(f.financialCode());
        this.genericNameId = f.genericNameId();
        this.strengthId = f.strengthId();
        this.tradeNameId = f.tradeNameId();
        this.dosageFormId = f.dosageFormId();
        this.extendedPropertyIds.clear();
        if (f.extendedPropertyIds() != null) {
            this.extendedPropertyIds.addAll(f.extendedPropertyIds());
        }
        this.excludeGenericInDescription = f.excludeGenericInDescription();
        this.packSize = f.packSize();
        this.packTypeId = f.packTypeId();
        this.moq = f.moq();
        this.packCost = f.packCost();
        this.markupPercent = f.markupPercent();
        this.contractId = f.contractId();
        this.vatExempt = f.vatExempt();
        this.breakPack = f.breakPack();
        this.routeId = f.routeId();
        this.directionId = f.directionId();
        this.administrationUnitId = f.administrationUnitId();
        this.schedule = f.schedule();
        this.storageTemperatureId = f.storageTemperatureId();
        this.storageConditions = blankToNull(f.storageConditions());
        this.injectable = f.injectable();
        this.paediatric = f.paediatric();
        this.pregnancy = f.pregnancy();
        this.productType = f.productType() == null ? ProductType.DRUG : f.productType();
        this.orderType = f.orderType();
        this.atcCode = blankToNull(f.atcCode());
        this.group1Id = f.group1Id();
        this.group2Id = f.group2Id();
        this.categoryId = f.categoryId();
        this.restrictionId = f.restrictionId();
        this.formularyLevelId = f.formularyLevelId();
        this.emlStatusId = f.emlStatusId();
        this.ven = f.ven();
        this.abc = f.abc();
        this.institution = f.institution();
        this.institutionFormulary = f.institutionFormulary();
        this.reorderStatus = f.reorderStatus();
        this.noReorderAlerts = f.noReorderAlerts();
        this.updatedAt = now;
    }

    public CatalogueFields fields() {
        return new CatalogueFields(ecn, nsn, financialCode, genericNameId, strengthId, tradeNameId, dosageFormId,
                Set.copyOf(extendedPropertyIds), excludeGenericInDescription, packSize, packTypeId, moq, packCost,
                markupPercent, contractId, vatExempt, breakPack, routeId, directionId, administrationUnitId,
                schedule, storageTemperatureId, storageConditions, injectable, paediatric, pregnancy, productType,
                orderType, atcCode, group1Id, group2Id, categoryId, restrictionId, formularyLevelId, emlStatusId,
                ven, abc, institution, institutionFormulary, reorderStatus, noReorderAlerts);
    }

    public UUID getProductId() {
        return productId;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
