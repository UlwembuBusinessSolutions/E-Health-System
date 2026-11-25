package co.ehealth.platform.pharmacy.catalogue;

import co.ehealth.platform.core.audit.AuditDetails;
import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.pharmacy.stock.AssortmentLevels;
import co.ehealth.platform.pharmacy.stock.ChangedFields;
import co.ehealth.platform.pharmacy.stock.DrugSchedule;
import co.ehealth.platform.pharmacy.stock.PharmacyFacilityProduct;
import co.ehealth.platform.pharmacy.stock.PharmacyFacilityProductRepository;
import co.ehealth.platform.pharmacy.stock.PharmacyProduct;
import co.ehealth.platform.pharmacy.stock.PharmacyProductRepository;
import co.ehealth.platform.pharmacy.stock.PharmacyProductService;
import co.ehealth.platform.pharmacy.stock.PharmacyValidationException;
import co.ehealth.platform.pharmacy.stock.ProductHandling;
import co.ehealth.platform.pharmacy.stock.StockBaseUnit;
import co.ehealth.platform.pharmacy.stock.StockCategory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

// Adds, reads and edits catalogue products. The stock product stays the
// identity the rest of the pharmacy uses, so every save goes through
// PharmacyProductService and carries over the few things it shows
// (description, generic name, strength, form, schedule 5/6, cold chain);
// the catalogue details and the clinic's stock profile are saved beside it.
@Service
public class ProductCatalogueService {

    // Where a save comes from. The editor follows Tshwane's rules for adding
    // a product and for stocking it at a clinic; the master-list import does
    // not, because the sheet has no bins or levels and Tshwane loads it the
    // same way.
    enum Source { EDITOR, IMPORT }

    private final PharmacyProductService productService;
    private final PharmacyProductRepository productRepository;
    private final PharmacyFacilityProductRepository assortmentRepository;
    private final ProductCatalogueRepository catalogueRepository;
    private final FacilityStockProfileRepository profileRepository;
    private final CatalogueLookupService lookupService;
    private final CatalogueListQuery listQuery;
    private final AuditLogService auditLogService;
    private final Clock clock;

    public ProductCatalogueService(PharmacyProductService productService,
                                   PharmacyProductRepository productRepository,
                                   PharmacyFacilityProductRepository assortmentRepository,
                                   ProductCatalogueRepository catalogueRepository,
                                   FacilityStockProfileRepository profileRepository,
                                   CatalogueLookupService lookupService, CatalogueListQuery listQuery,
                                   AuditLogService auditLogService, Clock clock) {
        this.productService = productService;
        this.productRepository = productRepository;
        this.assortmentRepository = assortmentRepository;
        this.catalogueRepository = catalogueRepository;
        this.profileRepository = profileRepository;
        this.lookupService = lookupService;
        this.listQuery = listQuery;
        this.auditLogService = auditLogService;
        this.clock = clock;
    }

    // A save from the editor. facilityId is the clinic the pharmacist is
    // working at; stockProfile is that clinic's profile. version is the
    // product's version when the editor opened it (null skips the check).
    public record ProductInput(String icn, String description, String barcode, StockBaseUnit stockUnit,
                               boolean active, CatalogueFields catalogue, UUID facilityId,
                               StockProfileFields stockProfile, Integer version) {
    }

    // What switching a product on for a clinic may fill in on the way.
    public record StockingDetails(Integer minimum, Integer maximum, UUID binLocationId, UUID group1Id) {
    }

    public record ProductView(UUID id, String icn, String description, String barcode, StockBaseUnit stockUnit,
                              boolean active, CatalogueFields catalogue, StockProfileFields stockProfile,
                              Long onHand, String autoCode, String suggestedDescription, boolean dispensingReady,
                              List<String> dispensingMissing, int version, String createdByName,
                              Instant createdAt, String updatedByName, Instant updatedAt) {
    }

    @Transactional(readOnly = true)
    public ProductView get(UUID productId, UUID facilityId) {
        return view(productService.get(productId), facilityId, lookupService.lookups());
    }

    // The ICN is the product's code, unique whatever its case or spacing.
    @Transactional(readOnly = true)
    public boolean icnTaken(String icn, UUID exceptProductId) {
        if (icn == null || icn.isBlank()) {
            return false;
        }
        return productRepository.findByCodeNormalized(icn)
                .filter(product -> !product.getId().equals(exceptProductId)).isPresent();
    }

    @Transactional
    public ProductView create(ProductInput input, UUID actorUserId, String actorName) {
        CatalogueLookups lookups = lookupService.lookups();
        UUID productId = create(input, lookups, actorUserId, actorName, Source.EDITOR);
        return view(productService.get(productId), input.facilityId(), lookups);
    }

    @Transactional
    public ProductView update(UUID productId, ProductInput input, UUID actorUserId, String actorName) {
        PharmacyProduct product = productService.get(productId);
        if (input.version() != null && input.version() != product.getVersion()) {
            throw new StaleProductException();
        }
        CatalogueLookups lookups = lookupService.lookups();
        update(product, input, lookups, actorUserId, actorName, Source.EDITOR);
        return view(productService.get(productId), input.facilityId(), lookups);
    }

    // The list's per-clinic switch. Switching on follows the editor's rules,
    // so the minimum, maximum, bin and Group 1 may be given here.
    @Transactional
    public ProductView setStocked(UUID productId, UUID facilityId, boolean stocked, StockingDetails details,
                                  UUID actorUserId, String actorName) {
        PharmacyProduct product = productService.get(productId);
        CatalogueLookups lookups = lookupService.lookups();
        CatalogueFields fields = fieldsOf(product);
        if (stocked && details != null && details.group1Id() != null) {
            fields = fields.withGroup1(details.group1Id());
        }
        StockProfileFields profile = currentProfile(productId, facilityId).stocking(stocked,
                details == null ? null : details.minimum(), details == null ? null : details.maximum(),
                details == null ? null : details.binLocationId());
        update(product, new ProductInput(product.getCode(), product.getDisplayName(), product.getBarcode(),
                product.getBaseUnit(), product.isActive(), fields, facilityId, profile, null), lookups,
                actorUserId, actorName, Source.EDITOR);
        return view(productService.get(productId), facilityId, lookups);
    }

    // The create and update steps proper. The master-list import calls these
    // with one lookup snapshot for the whole sheet.
    UUID create(ProductInput input, CatalogueLookups lookups, UUID actorUserId, String actorName, Source source) {
        if (input.facilityId() == null) {
            throw new PharmacyValidationException("Choose the clinic you are adding this product for.");
        }
        CatalogueFields fields = input.catalogue();
        StockProfileFields profile = input.stockProfile() == null
                ? StockProfileFields.notStocked().stocking(true, null, null, null) : input.stockProfile();
        requireValid(fields, profile, lookups);
        if (source == Source.EDITOR) {
            requireCompleteForAdding(fields, profile);
            if (profile.stocked()) {
                requireStockable(fields, profile);
            }
        }
        StockBaseUnit stockUnit = input.stockUnit() == null ? StockBaseUnit.SEALED_PACK : input.stockUnit();
        PharmacyProduct product = productService.create(input.icn().trim(), input.description().trim(),
                lookups.label(fields.genericNameId()), lookups.label(fields.strengthId()),
                lookups.label(fields.dosageFormId()), stockCategory(fields.productType()), stockUnit,
                unitsPerPack(stockUnit, fields.packSize(), null),
                blankToNull(input.barcode()), null, true, true, storageText(fields, lookups, null),
                new ProductHandling(false, registerSchedule(fields.schedule(), null),
                        coldChain(fields, lookups, false), null),
                input.facilityId(), profile.minimum(), profile.maximum(), actorUserId, actorName);
        UUID productId = product.getId();
        catalogueRepository.save(new ProductCatalogueEntry(productId, fields, clock.instant()));
        saveProfile(productId, input.facilityId(), profile);
        if (!profile.stocked()) {
            // Creating the stock product put it on this clinic's list; a
            // product added as "not stocked here" comes straight off again.
            assortmentRepository.findByProductIdAndFacilityId(productId, input.facilityId()).ifPresent(row -> {
                row.setStocked(false);
                assortmentRepository.save(row);
            });
        }
        if (!input.active()) {
            productService.archive(productId, actorUserId, actorName);
        }
        auditLogService.append(actorUserId, input.facilityId(), "PRODUCT_CATALOGUE_DETAILS_ADDED", "PharmacyProduct",
                productId.toString(), null, AuditDetails.of(snapshot(product.getCode(), fields, profile, lookups)));
        return productId;
    }

    void update(PharmacyProduct product, ProductInput input, CatalogueLookups lookups, UUID actorUserId,
                String actorName, Source source) {
        UUID productId = product.getId();
        UUID facilityId = input.facilityId();
        if (!product.getCode().trim().equalsIgnoreCase(input.icn().trim())) {
            throw new PharmacyValidationException(
                    "The ICN cannot be changed once a product is saved. Add a new product instead.");
        }
        CatalogueFields fields = input.catalogue();
        StockProfileFields profile = facilityId == null ? null : input.stockProfile();
        requireValid(fields, profile, lookups);
        ProductCatalogueEntry entry = catalogueRepository.findById(productId).orElse(null);
        StockProfileFields currentProfile = profile == null ? null : currentProfile(productId, facilityId);
        boolean wasStocked = currentProfile != null && currentProfile.stocked();
        if (source == Source.EDITOR && profile != null && profile.stocked() && !wasStocked) {
            requireStockable(fields, profile);
        }

        Object[] before = snapshot(product.getCode(), entry == null ? blankFor(product) : entry.fields(),
                currentProfile, lookups);
        Object[] after = snapshot(product.getCode(), fields, profile, lookups);
        String description = input.description().trim();
        String generic = orKeep(lookups.label(fields.genericNameId()), product.getGenericName());
        String strength = orKeep(lookups.label(fields.strengthId()), product.getStrength());
        String form = orKeep(lookups.label(fields.dosageFormId()), product.getDosageForm());
        String barcode = blankToNull(input.barcode());
        Integer packSize = unitsPerPack(product.getBaseUnit(), fields.packSize(), product.getPackSize());
        String storage = storageText(fields, lookups, product.getStorageInstructions());
        DrugSchedule schedule = registerSchedule(fields.schedule(), product.getSchedule());
        boolean coldChain = coldChain(fields, lookups, product.isColdChain());
        boolean productChanged = !description.equals(product.getDisplayName())
                || !Objects.equals(generic, product.getGenericName()) || !Objects.equals(strength, product.getStrength())
                || !Objects.equals(form, product.getDosageForm()) || !Objects.equals(barcode, product.getBarcode())
                || !Objects.equals(packSize, product.getPackSize())
                || !Objects.equals(storage, product.getStorageInstructions()) || schedule != product.getSchedule()
                || coldChain != product.isColdChain() || input.active() != product.isActive();
        if (!productChanged && Arrays.equals(before, after)) {
            return; // nothing to save, so nothing to record either
        }

        // Saving the stock product moves its version, so an editor holding
        // the old version can tell someone else saved in the meantime.
        productService.updateDetails(productId, description, generic, strength, form, packSize, barcode,
                product.getManufacturer(), storage, schedule, coldChain, product.getPreferredSupplierId(),
                AssortmentLevels.NONE, actorUserId, actorName);
        if (entry == null) {
            catalogueRepository.save(new ProductCatalogueEntry(productId, fields, clock.instant()));
        } else {
            entry.apply(fields, clock.instant());
            catalogueRepository.save(entry);
        }
        if (profile != null) {
            saveProfile(productId, facilityId, profile);
            productService.setStockedAtFacility(productId, facilityId, profile.stocked(), actorUserId);
            productService.replaceLevels(productId, facilityId, profile.minimum(), profile.maximum());
        }
        if (input.active() != product.isActive()) {
            if (input.active()) {
                productService.reactivate(productId, actorUserId, actorName);
            } else {
                productService.archive(productId, actorUserId, actorName);
            }
        }
        if (!Arrays.equals(before, after)) {
            ChangedFields changes = ChangedFields.between(before, after, "code");
            auditLogService.append(actorUserId, facilityId, "PRODUCT_CATALOGUE_DETAILS_UPDATED",
                    "PharmacyProduct", productId.toString(), changes.before(), changes.after());
        }
    }

    // The catalogue details on file for a product, or blank ones for a
    // product that was added before the catalogue existed.
    CatalogueFields fieldsOf(PharmacyProduct product) {
        return catalogueRepository.findById(product.getId()).map(ProductCatalogueEntry::fields)
                .orElseGet(() -> blankFor(product));
    }

    StockProfileFields currentProfile(UUID productId, UUID facilityId) {
        PharmacyFacilityProduct assortment = assortmentRepository
                .findByProductIdAndFacilityId(productId, facilityId).orElse(null);
        FacilityStockProfile profile = profileRepository.findByProductIdAndFacilityId(productId, facilityId)
                .orElseGet(() -> new FacilityStockProfile(productId, facilityId));
        return profile.fields(assortment != null && assortment.isActive(),
                assortment == null ? null : assortment.getReorderThreshold(),
                assortment == null ? null : assortment.getTargetQuantity());
    }

    // Whether the clinic has ever had the product on its list (stocked or not).
    boolean clinicKnowsProduct(UUID productId, UUID facilityId) {
        return assortmentRepository.findByProductIdAndFacilityId(productId, facilityId).isPresent();
    }

    // Numbers too big for their columns, and min above max, as the pharmacist
    // would be told; the import checks rows with this before saving any.
    static void requireStorable(CatalogueFields f, StockProfileFields p) {
        digits(f.packSize(), 9, "The pack size");
        digits(f.packCost(), 12, "The pack cost");
        digits(f.markupPercent(), 5, "The markup");
        if (p != null) {
            digits(p.reorderPoint(), 10, "The reorder point");
            digits(p.safetyFactor(), 4, "The safety factor");
            digits(p.avgMonthlyConsumption(), 10, "The average monthly use");
            digits(p.stdDeviation(), 10, "The standard deviation");
            if (p.minimum() != null && p.maximum() != null && p.minimum() > p.maximum()) {
                throw new PharmacyValidationException("The minimum cannot be more than the maximum.");
            }
        }
    }

    private ProductView view(PharmacyProduct product, UUID facilityId, CatalogueLookups lookups) {
        CatalogueFields fields = fieldsOf(product);
        // Only the catalogue's own choices build the suggestion, as in the
        // editor, so a description typed by hand is never mistaken for one.
        String generic = lookups.label(fields.genericNameId());
        String strength = lookups.label(fields.strengthId());
        String form = lookups.label(fields.dosageFormId());
        return new ProductView(product.getId(), product.getCode(), product.getDisplayName(), product.getBarcode(),
                product.getBaseUnit(), product.isActive(), fields,
                facilityId == null ? null : currentProfile(product.getId(), facilityId),
                facilityId == null ? null : listQuery.onHand(product.getId(), facilityId),
                ProductDescription.autoCode(generic, strength, form, fields.packSize()),
                ProductDescription.suggest(generic, strength, form, fields.packSize(),
                        lookups.label(fields.packTypeId()), lookups.label(fields.routeId()),
                        fields.excludeGenericInDescription()),
                fields.dispensingReady(), ProductDescription.missingForDispensing(fields), product.getVersion(),
                product.getCreatedByName(), product.getCreatedAt(), product.getUpdatedByName(),
                product.getUpdatedAt());
    }

    private void saveProfile(UUID productId, UUID facilityId, StockProfileFields fields) {
        FacilityStockProfile profile = profileRepository.findByProductIdAndFacilityId(productId, facilityId)
                .orElseGet(() -> new FacilityStockProfile(productId, facilityId));
        profile.apply(fields, clock.instant());
        profileRepository.save(profile);
    }

    private static void requireValid(CatalogueFields f, StockProfileFields profile, CatalogueLookups lookups) {
        lookups.require(CatalogueList.GENERIC_NAME, f.genericNameId());
        lookups.require(CatalogueList.STRENGTH, f.strengthId());
        lookups.require(CatalogueList.TRADE_NAME, f.tradeNameId());
        lookups.require(CatalogueList.DOSAGE_FORM, f.dosageFormId());
        lookups.requireAll(CatalogueList.EXTENDED_PROPERTY, f.extendedPropertyIds());
        lookups.require(CatalogueList.PACK_TYPE, f.packTypeId());
        lookups.require(CatalogueList.CONTRACT, f.contractId());
        lookups.require(CatalogueList.ROUTE, f.routeId());
        lookups.require(CatalogueList.DIRECTION, f.directionId());
        lookups.require(CatalogueList.ADMINISTRATION_UNIT, f.administrationUnitId());
        lookups.require(CatalogueList.STORAGE_TEMPERATURE, f.storageTemperatureId());
        lookups.require(CatalogueList.GROUP_1, f.group1Id());
        lookups.require(CatalogueList.GROUP_2, f.group2Id());
        lookups.require(CatalogueList.CATEGORY, f.categoryId());
        lookups.require(CatalogueList.RESTRICTION, f.restrictionId());
        lookups.require(CatalogueList.FORMULARY_LEVEL, f.formularyLevelId());
        lookups.require(CatalogueList.EML_STATUS, f.emlStatusId());
        if (profile != null) {
            lookups.require(CatalogueList.BIN_LOCATION, profile.binLocationId());
        }
        requireStorable(f, profile);
    }

    // Tshwane's "Add New Product" form will not save without these.
    private static void requireCompleteForAdding(CatalogueFields f, StockProfileFields p) {
        List<String> missing = new ArrayList<>();
        need(missing, f.ecn(), "ECN");
        need(missing, f.nsn(), "NSN");
        need(missing, f.genericNameId(), "Generic name");
        need(missing, f.strengthId(), "Strength");
        need(missing, f.dosageFormId(), "Form");
        need(missing, f.packSize(), "Pack size");
        need(missing, f.packCost(), "Pack cost");
        need(missing, f.routeId(), "Route (MOA)");
        need(missing, f.schedule(), "Schedule");
        need(missing, f.orderType(), "Order type");
        need(missing, f.atcCode(), "ATC");
        need(missing, f.group1Id(), "Group 1");
        need(missing, p.safetyStock(), "Safety stock");
        need(missing, p.minimum(), "Minimum");
        need(missing, p.maximum(), "Maximum");
        if (!missing.isEmpty()) {
            throw new PharmacyValidationException("A new product needs: " + String.join(", ", missing) + ".");
        }
    }

    // Tshwane will not switch a product on for a clinic without these.
    private static void requireStockable(CatalogueFields f, StockProfileFields p) {
        List<String> missing = new ArrayList<>();
        need(missing, p.minimum(), "Minimum");
        need(missing, p.maximum(), "Maximum");
        need(missing, p.binLocationId(), "Bin location");
        need(missing, f.group1Id(), "Group 1");
        if (!missing.isEmpty()) {
            throw new PharmacyValidationException("Before stocking it at this clinic, fill in: "
                    + String.join(", ", missing) + ".");
        }
    }

    private static void need(List<String> missing, Object value, String name) {
        if (value == null || value instanceof String text && text.isBlank()) {
            missing.add(name);
        }
    }

    private static void digits(BigDecimal value, int wholeDigits, String name) {
        if (value != null && value.precision() - value.scale() > wholeDigits) {
            throw new PharmacyValidationException(name + " is too large.");
        }
    }

    // Everything a save can change, in words, for the audit trail. A null
    // profile (a save made without a clinic) leaves the clinic's part out of
    // both sides, so it never shows as a change.
    private static Object[] snapshot(String code, CatalogueFields f, StockProfileFields p,
                                     CatalogueLookups lookups) {
        return new Object[] {"code", code, "ecn", f.ecn(), "nsn", f.nsn(), "financialCode", f.financialCode(),
                "genericName", lookups.label(f.genericNameId()), "strength", lookups.label(f.strengthId()),
                "tradeName", lookups.label(f.tradeNameId()), "form", lookups.label(f.dosageFormId()),
                "extendedProperties", lookups.labels(f.extendedPropertyIds()),
                "excludeGenericInDescription", f.excludeGenericInDescription(),
                "packSize", ProductDescription.plain(f.packSize()), "packType", lookups.label(f.packTypeId()),
                "moq", f.moq(), "packCost", ProductDescription.plain(f.packCost()),
                "markupPercent", ProductDescription.plain(f.markupPercent()),
                "contract", lookups.label(f.contractId()), "vatExempt", f.vatExempt(), "breakPack", f.breakPack(),
                "route", lookups.label(f.routeId()), "direction", lookups.label(f.directionId()),
                "administrationUnit", lookups.label(f.administrationUnitId()), "schedule", f.schedule(),
                "storageTemperature", lookups.label(f.storageTemperatureId()),
                "storageConditions", f.storageConditions(), "injectable", f.injectable(),
                "paediatric", f.paediatric(), "pregnancy", f.pregnancy(),
                "productType", name(f.productType()), "orderType", name(f.orderType()), "atc", f.atcCode(),
                "group1", lookups.label(f.group1Id()), "group2", lookups.label(f.group2Id()),
                "category", lookups.label(f.categoryId()), "restriction", lookups.label(f.restrictionId()),
                "formularyLevel", lookups.label(f.formularyLevelId()), "emlStatus", lookups.label(f.emlStatusId()),
                "ven", name(f.ven()), "abc", name(f.abc()), "institution", f.institution(),
                "institutionFormulary", f.institutionFormulary(), "reorderStatus", name(f.reorderStatus()),
                "noReorderAlerts", f.noReorderAlerts(),
                "stockedAtClinic", p == null ? null : p.stocked(),
                "binLocation", p == null ? null : lookups.label(p.binLocationId()),
                "minimum", p == null ? null : p.minimum(),
                "maximum", p == null ? null : p.maximum(),
                "safetyStock", p == null ? null : p.safetyStock(),
                "leadTimeDays", p == null ? null : p.leadTimeDays(),
                "reviewPeriodDays", p == null ? null : p.reviewPeriodDays(),
                "reorderPoint", p == null ? null : ProductDescription.plain(p.reorderPoint()),
                "safetyFactor", p == null ? null : ProductDescription.plain(p.safetyFactor()),
                "orderCycleDays", p == null ? null : p.orderCycleDays(),
                "autoReturn", p == null ? null : p.autoReturn(),
                "avgMonthlyConsumption", p == null ? null : ProductDescription.plain(p.avgMonthlyConsumption()),
                "stdDeviation", p == null ? null : ProductDescription.plain(p.stdDeviation()),
                "serviceLevelZ", p == null ? null : ProductDescription.plain(p.serviceLevelZ())};
    }

    private static CatalogueFields blankFor(PharmacyProduct product) {
        return CatalogueFields.blank(switch (product.getCategory()) {
            case MEDICINE -> ProductType.DRUG;
            case SUPPLY -> ProductType.MEDICAL_SUPPLY;
            case DEVICE -> ProductType.OTHER;
        });
    }

    // The stock product's pack size is how many stock units make a pack, so
    // it only means something when stock is counted in tablets, capsules or
    // single items (a 56-tablet pack). Counted in packs, bottles or vials, a
    // pack is one unit and it stays empty. A pack size that is not a whole
    // number (3.5 g) cannot be counted in units, so the current value stays.
    private static Integer unitsPerPack(StockBaseUnit unit, BigDecimal packSize, Integer current) {
        boolean countsUnits = unit == StockBaseUnit.TABLET || unit == StockBaseUnit.CAPSULE
                || unit == StockBaseUnit.EACH;
        if (!countsUnits) {
            return current;
        }
        if (packSize == null || packSize.signum() <= 0 || packSize.stripTrailingZeros().scale() > 0) {
            return current;
        }
        return packSize.intValueExact();
    }

    private static StockCategory stockCategory(ProductType type) {
        return type == null || type == ProductType.DRUG ? StockCategory.MEDICINE : StockCategory.SUPPLY;
    }

    // Only schedules 5 and 6 exist on the stock product (they drive the
    // scheduled-medicine register). A catalogue product with no schedule
    // entered keeps whatever the stock product already had.
    private static DrugSchedule registerSchedule(Integer schedule, DrugSchedule current) {
        if (schedule == null) {
            return current;
        }
        return schedule == 5 ? DrugSchedule.S5 : schedule == 6 ? DrugSchedule.S6 : null;
    }

    // The storage temperature's own "Cold chain" field decides it, not the
    // wording of its name, so renaming a temperature cannot change it.
    private static boolean coldChain(CatalogueFields fields, CatalogueLookups lookups, boolean current) {
        if (fields.storageTemperatureId() == null) {
            return current;
        }
        return "Yes".equals(lookups.attribute(fields.storageTemperatureId(), "coldChain"));
    }

    private static String storageText(CatalogueFields fields, CatalogueLookups lookups, String current) {
        String temperature = lookups.label(fields.storageTemperatureId());
        String conditions = blankToNull(fields.storageConditions());
        if (temperature == null && conditions == null) {
            return current;
        }
        return temperature == null ? conditions : conditions == null ? temperature : temperature + ". " + conditions;
    }

    private static String orKeep(String value, String current) {
        return value == null ? current : value;
    }

    private static String name(Enum<?> value) {
        return value == null ? null : value.name();
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
