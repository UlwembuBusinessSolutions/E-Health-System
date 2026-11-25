package co.ehealth.platform.pharmacy.stock;

import co.ehealth.platform.core.audit.AuditDetails;
import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.pharmacy.supplier.PharmacySupplierRepository;
import co.ehealth.platform.pharmacy.supplier.SupplierNotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class PharmacyProductService {

    public static final int MAX_PAGE_SIZE = 100;

    private final PharmacyProductRepository productRepository;
    private final PharmacyFacilityProductRepository facilityProductRepository;
    private final PharmacyStockAccountRepository stockAccountRepository;
    private final PharmacySupplierRepository supplierRepository;
    private final AuditLogService auditLogService;
    private final Clock clock;

    public PharmacyProductService(PharmacyProductRepository productRepository,
                                   PharmacyFacilityProductRepository facilityProductRepository,
                                   PharmacyStockAccountRepository stockAccountRepository,
                                   PharmacySupplierRepository supplierRepository, AuditLogService auditLogService,
                                   Clock clock) {
        this.productRepository = productRepository;
        this.facilityProductRepository = facilityProductRepository;
        this.stockAccountRepository = stockAccountRepository;
        this.supplierRepository = supplierRepository;
        this.auditLogService = auditLogService;
        this.clock = clock;
    }

    public Page<PharmacyProduct> search(String search, boolean activeOnly, int page, int size) {
        int boundedSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        Pageable pageable = PageRequest.of(Math.max(page, 0), boundedSize, Sort.by(Sort.Direction.ASC, "displayName"));
        return productRepository.search(search == null ? "" : search.trim(), activeOnly, pageable);
    }

    public PharmacyProduct get(UUID productId) {
        return productRepository.findById(productId).orElseThrow(PharmacyProductNotFoundException::new);
    }

    // Product creation never moves quantity (rule 1) — a fresh product
    // always starts with zero stock accounts. facilityId is required so
    // the very first assortment entry exists immediately (plan section 4's
    // add workflow step 5) rather than leaving a product uncatalogued
    // anywhere until a second, separate call.
    @Transactional
    public PharmacyProduct create(String code, String displayName, String genericName, String strength,
                                   String dosageForm, StockCategory category, StockBaseUnit baseUnit,
                                   Integer packSize, String barcode, String manufacturer, boolean batchTracked,
                                   boolean expiryTracked, String storageInstructions, ProductHandling handling,
                                   UUID facilityId, Integer reorderThreshold, Integer targetQuantity,
                                   UUID actorUserId, String actorName) {
        requireValidTracking(batchTracked, handling);
        if (productRepository.findByCodeNormalized(code).isPresent()) {
            throw new DuplicateProductCodeException(code);
        }
        Instant now = clock.instant();
        PharmacyProduct product = productRepository.save(new PharmacyProduct(code, displayName, genericName,
                strength, dosageForm, category, baseUnit, packSize, barcode, manufacturer, batchTracked,
                expiryTracked, storageInstructions, handling, actorUserId, actorName, now));
        facilityProductRepository.save(new PharmacyFacilityProduct(product.getId(), facilityId, reorderThreshold,
                targetQuantity, now));
        auditLogService.append(actorUserId, facilityId, "PHARMACY_PRODUCT_CREATED", "PharmacyProduct",
                product.getId().toString(), null,
                AuditDetails.of("code", product.getCode(), "name", product.getDisplayName(),
                        "category", product.getCategory(), "baseUnit", product.getBaseUnit(),
                        "schedule", product.getSchedule(), "batchTracked", product.isBatchTracked(),
                        "expiryTracked", product.isExpiryTracked(), "serialTracked", product.isSerialTracked()));
        return product;
    }

    // Metadata only — baseUnit/batchTracked/expiryTracked are frozen after
    // creation (PharmacyProduct.updateDetails()'s own why-note); a material
    // change to any of those needs a new product, not an edit here.
    @Transactional
    public PharmacyProduct updateDetails(UUID productId, String displayName, String genericName, String strength,
                                          String dosageForm, Integer packSize, String barcode, String manufacturer,
                                          String storageInstructions, DrugSchedule schedule, boolean coldChain,
                                          UUID preferredSupplierId, AssortmentLevels levels, UUID actorUserId,
                                          String actorName) {
        PharmacyProduct product = get(productId);
        requireSupplierExists(preferredSupplierId);
        PharmacyFacilityProduct assortment = levels.isPresent()
                ? facilityProductRepository.findByProductIdAndFacilityId(productId, levels.facilityId()).orElse(null)
                : null;
        Object[] before = editableFields(product, assortment);

        product.updateDetails(displayName, genericName, strength, dosageForm, packSize, barcode, manufacturer,
                storageInstructions, actorUserId, actorName, clock.instant());
        product.updateHandling(schedule, coldChain, preferredSupplierId);
        if (levels.isPresent()) {
            assortment = updateAssortmentLevels(productId, levels, assortment);
        }
        PharmacyProduct saved = productRepository.save(product);

        Object[] after = editableFields(product, assortment);
        if (!java.util.Arrays.equals(before, after)) {
            ChangedFields changes = ChangedFields.between(before, after, "code");
            auditLogService.append(actorUserId, levels.facilityId(), "PHARMACY_PRODUCT_UPDATED", "PharmacyProduct",
                    productId.toString(), changes.before(), changes.after());
        }
        return saved;
    }

    // Everything an edit can change, as audit key/value pairs. The levels
    // belong to one facility's assortment row and are null when the edit
    // did not touch them (or that facility never stocked the product).
    private static Object[] editableFields(PharmacyProduct product, PharmacyFacilityProduct assortment) {
        return new Object[] {"code", product.getCode(), "name", product.getDisplayName(),
                "genericName", product.getGenericName(), "strength", product.getStrength(),
                "dosageForm", product.getDosageForm(), "packSize", product.getPackSize(),
                "barcode", product.getBarcode(), "manufacturer", product.getManufacturer(),
                "storageInstructions", product.getStorageInstructions(), "schedule", product.getSchedule(),
                "coldChain", product.isColdChain(), "preferredSupplierId", product.getPreferredSupplierId(),
                "reorderThreshold", assortment == null ? null : assortment.getReorderThreshold(),
                "targetQuantity", assortment == null ? null : assortment.getTargetQuantity()};
    }

    // The levels belong to the facility's assortment row, which a product
    // edited from a facility that never stocked it gets created on the spot.
    private PharmacyFacilityProduct updateAssortmentLevels(UUID productId, AssortmentLevels levels,
                                                           PharmacyFacilityProduct existing) {
        PharmacyFacilityProduct assortment = existing != null ? existing
                : getOrCreateAssortment(productId, levels.facilityId(), levels.reorderThreshold(),
                        levels.targetQuantity());
        assortment.updateLevels(levels.reorderThreshold(), levels.targetQuantity());
        facilityProductRepository.save(assortment);
        return assortment;
    }

    // A serial-tracked unit is its own identity while a lot is a group of
    // interchangeable units, so a product cannot be both.
    private void requireValidTracking(boolean batchTracked, ProductHandling handling) {
        if (handling.serialTracked() && batchTracked) {
            throw new PharmacyValidationException(
                    "A product can be tracked by serial number or by lot, not both. Choose one.");
        }
        requireSupplierExists(handling.preferredSupplierId());
    }

    private void requireSupplierExists(UUID supplierId) {
        if (supplierId != null && !supplierRepository.existsById(supplierId)) {
            throw new SupplierNotFoundException();
        }
    }

    // plan section 4: "Before archiving require no physical balance in any
    // bucket..." — Phase 1 has no in-transit/mapped-obligation concepts
    // yet, so this checks physical balance only (ProductHasStockException's
    // own why-note). The product catalogue is shared by every facility, so
    // the audit entry carries no facility.
    @Transactional
    public PharmacyProduct archive(UUID productId, UUID actorUserId, String actorName) {
        PharmacyProduct product = get(productId);
        List<PharmacyStockAccount> accounts = stockAccountRepository.findByProductId(productId);
        boolean hasStock = accounts.stream().anyMatch(a -> a.getQuantity() > 0);
        if (hasStock) {
            throw new ProductHasStockException();
        }
        product.archive(actorUserId, actorName, clock.instant());
        PharmacyProduct saved = productRepository.save(product);
        auditLogService.append(actorUserId, null, "PHARMACY_PRODUCT_ARCHIVED", "PharmacyProduct",
                productId.toString(), null, AuditDetails.of("code", product.getCode(), "name",
                        product.getDisplayName()));
        return saved;
    }

    @Transactional
    public PharmacyProduct reactivate(UUID productId, UUID actorUserId, String actorName) {
        PharmacyProduct product = get(productId);
        product.reactivate(actorUserId, actorName, clock.instant());
        PharmacyProduct saved = productRepository.save(product);
        auditLogService.append(actorUserId, null, "PHARMACY_PRODUCT_REACTIVATED", "PharmacyProduct",
                productId.toString(), null, AuditDetails.of("code", product.getCode(), "name",
                        product.getDisplayName()));
        return saved;
    }

    // The catalogue's per-clinic switch. A clinic cannot drop a product it
    // still holds: the stock would vanish from its stock list while staying
    // on the shelf.
    @Transactional
    public void setStockedAtFacility(UUID productId, UUID facilityId, boolean stocked, UUID actorUserId) {
        PharmacyProduct product = get(productId);
        PharmacyFacilityProduct assortment = facilityProductRepository
                .findByProductIdAndFacilityId(productId, facilityId).orElse(null);
        boolean wasStocked = assortment != null && assortment.isActive();
        if (wasStocked == stocked) {
            return;
        }
        if (assortment == null) {
            assortment = new PharmacyFacilityProduct(productId, facilityId, null, null, clock.instant());
        }
        if (!stocked && stockAccountRepository.findPositiveByFacility(facilityId).stream()
                .anyMatch(account -> productId.equals(account.getProductId()))) {
            throw new PharmacyValidationException("This clinic still has stock of " + product.getDisplayName()
                    + ". Use or move the stock before removing the product from the clinic.");
        }
        assortment.setStocked(stocked);
        facilityProductRepository.save(assortment);
        auditLogService.append(actorUserId, facilityId,
                stocked ? "PRODUCT_STOCKED_AT_CLINIC" : "PRODUCT_REMOVED_FROM_CLINIC", "PharmacyProduct",
                productId.toString(), null,
                AuditDetails.of("code", product.getCode(), "name", product.getDisplayName()));
    }

    // The catalogue's minimum and maximum for a clinic that has the product
    // on its list; a clinic without that row keeps none.
    @Transactional
    public void replaceLevels(UUID productId, UUID facilityId, Integer reorderThreshold, Integer targetQuantity) {
        facilityProductRepository.findByProductIdAndFacilityId(productId, facilityId).ifPresent(assortment -> {
            assortment.replaceLevels(reorderThreshold, targetQuantity);
            facilityProductRepository.save(assortment);
        });
    }

    // Loading stock (opening stock, a CSV import) puts the product on the
    // clinic's list, switching it back on if the clinic had dropped it, so
    // stock never sits at a clinic that says it does not keep the product.
    @Transactional
    public PharmacyFacilityProduct ensureStocked(UUID productId, UUID facilityId) {
        PharmacyFacilityProduct assortment = getOrCreateAssortment(productId, facilityId, null, null);
        if (!assortment.isActive()) {
            assortment.setStocked(true);
            facilityProductRepository.save(assortment);
        }
        return assortment;
    }

    public PharmacyFacilityProduct getOrCreateAssortment(UUID productId, UUID facilityId, Integer reorderThreshold,
                                                          Integer targetQuantity) {
        return facilityProductRepository.findByProductIdAndFacilityId(productId, facilityId)
                .orElseGet(() -> facilityProductRepository.save(new PharmacyFacilityProduct(productId, facilityId,
                        reorderThreshold, targetQuantity, clock.instant())));
    }

    public List<PharmacyFacilityProduct> listAssortment(UUID facilityId) {
        return facilityProductRepository.findByFacilityIdAndActiveTrue(facilityId);
    }
}
