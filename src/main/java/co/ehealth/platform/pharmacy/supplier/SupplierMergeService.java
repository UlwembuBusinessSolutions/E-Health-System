package co.ehealth.platform.pharmacy.supplier;

import co.ehealth.platform.core.audit.AuditDetails;
import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.pharmacy.stock.PharmacyProductRepository;
import co.ehealth.platform.pharmacy.stock.PharmacyReceiptRepository;
import co.ehealth.platform.pharmacy.purchasing.PurchaseOrderRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.UUID;

// Folds a duplicate supplier into the real one. Everything that pointed at
// the source — receipts, purchase orders, product order lists, products'
// preferred supplier — moves to the target in ONE transaction, so a failure
// half way never leaves records split across two copies of the same company.
@Service
public class SupplierMergeService {

    private final SupplierService supplierService;
    private final PharmacySupplierRepository supplierRepository;
    private final PharmacySupplierProductRepository supplierProductRepository;
    private final PharmacyReceiptRepository receiptRepository;
    private final PurchaseOrderRepository purchaseOrderRepository;
    private final PharmacyProductRepository productRepository;
    private final SupplierContactRepository contactRepository;
    private final DefaultSupplierRepository defaultSupplierRepository;
    private final AuditLogService auditLogService;
    private final Clock clock;

    public SupplierMergeService(SupplierService supplierService, PharmacySupplierRepository supplierRepository,
                                PharmacySupplierProductRepository supplierProductRepository,
                                PharmacyReceiptRepository receiptRepository,
                                PurchaseOrderRepository purchaseOrderRepository,
                                PharmacyProductRepository productRepository,
                                SupplierContactRepository contactRepository,
                                DefaultSupplierRepository defaultSupplierRepository, AuditLogService auditLogService,
                                Clock clock) {
        this.supplierService = supplierService;
        this.supplierRepository = supplierRepository;
        this.supplierProductRepository = supplierProductRepository;
        this.receiptRepository = receiptRepository;
        this.purchaseOrderRepository = purchaseOrderRepository;
        this.productRepository = productRepository;
        this.contactRepository = contactRepository;
        this.defaultSupplierRepository = defaultSupplierRepository;
        this.auditLogService = auditLogService;
        this.clock = clock;
    }

    @Transactional
    public PharmacySupplier merge(UUID sourceSupplierId, UUID targetSupplierId, UUID actorUserId) {
        if (sourceSupplierId.equals(targetSupplierId)) {
            throw new InvalidSupplierStateException("A supplier can't be merged into itself. Pick a different supplier to keep.");
        }
        PharmacySupplier source = supplierService.get(sourceSupplierId);
        PharmacySupplier target = supplierService.get(targetSupplierId);
        if (source.wasMerged()) {
            throw new InvalidSupplierStateException("\"" + source.getName() + "\" has already been merged into another supplier.");
        }
        if (!target.isActive()) {
            throw new InvalidSupplierStateException("\"" + target.getName()
                    + "\" is inactive. Make it active first, or merge into an active supplier.");
        }

        receiptRepository.repointSupplier(sourceSupplierId, targetSupplierId);
        purchaseOrderRepository.repointSupplier(sourceSupplierId, targetSupplierId);
        supplierProductRepository.copyLinks(sourceSupplierId, targetSupplierId);
        supplierProductRepository.deleteAllForSupplier(sourceSupplierId);
        productRepository.repointPreferredSupplier(sourceSupplierId, targetSupplierId);
        contactRepository.repointSupplier(sourceSupplierId, targetSupplierId);
        defaultSupplierRepository.repointSupplier(sourceSupplierId, targetSupplierId);

        source.archiveAsMergedInto(targetSupplierId, clock.instant());
        supplierRepository.save(source);
        // Logged against the supplier that disappeared, since its record is
        // the one that changed; the survivor is named so the trail reads both
        // ways. The supplier directory is shared, so there is no facility.
        auditLogService.append(actorUserId, null, "SUPPLIER_MERGED", "PharmacySupplier",
                sourceSupplierId.toString(), null, AuditDetails.of("mergedSupplier", source.getName(),
                        "mergedInto", target.getName(), "mergedIntoId", targetSupplierId));
        return target;
    }
}
