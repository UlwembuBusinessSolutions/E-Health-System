package co.ehealth.platform.pharmacy.supplier;

import co.ehealth.platform.core.audit.AuditDetails;
import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.pharmacy.stock.PharmacyProduct;
import co.ehealth.platform.pharmacy.stock.PharmacyProductNotFoundException;
import co.ehealth.platform.pharmacy.stock.PharmacyProductRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

// Maintains a supplier's order list. Both operations are idempotent — linking
// twice or unlinking something never linked is not an error, so a double
// click or a retry is harmless — and, since nothing changed, leaves no
// audit entry either.
@Service
public class SupplierProductLinkService {

    private final SupplierService supplierService;
    private final PharmacySupplierProductRepository supplierProductRepository;
    private final PharmacyProductRepository productRepository;
    private final AuditLogService auditLogService;
    private final Clock clock;

    public SupplierProductLinkService(SupplierService supplierService,
                                      PharmacySupplierProductRepository supplierProductRepository,
                                      PharmacyProductRepository productRepository, AuditLogService auditLogService,
                                      Clock clock) {
        this.supplierService = supplierService;
        this.supplierProductRepository = supplierProductRepository;
        this.productRepository = productRepository;
        this.auditLogService = auditLogService;
        this.clock = clock;
    }

    @Transactional
    public void link(UUID supplierId, UUID productId, UUID actorUserId) {
        PharmacySupplier supplier = supplierService.get(supplierId);
        if (!supplier.isActive()) {
            throw new InvalidSupplierStateException("\"" + supplier.getName()
                    + "\" is inactive. Make it active before linking products to it.");
        }
        PharmacyProduct product = productRepository.findById(productId)
                .orElseThrow(PharmacyProductNotFoundException::new);
        var key = new PharmacySupplierProduct.Key(supplierId, productId);
        if (!supplierProductRepository.existsById(key)) {
            supplierProductRepository.save(new PharmacySupplierProduct(supplierId, productId, clock.instant()));
            audit(actorUserId, "PRODUCT_LINKED_TO_SUPPLIER", supplier, productId, product.getCode());
        }
    }

    @Transactional
    public void unlink(UUID supplierId, UUID productId, UUID actorUserId) {
        PharmacySupplier supplier = supplierService.get(supplierId);
        var key = new PharmacySupplierProduct.Key(supplierId, productId);
        if (supplierProductRepository.existsById(key)) {
            supplierProductRepository.deleteById(key);
            String productCode = productRepository.findById(productId).map(PharmacyProduct::getCode).orElse(null);
            audit(actorUserId, "PRODUCT_UNLINKED_FROM_SUPPLIER", supplier, productId, productCode);
        }
    }

    /** How many links a bulk change made and removed. */
    public record Change(int linked, int unlinked) {
    }

    // Links and unlinks many products in one go (Tshwane's "Link / Unlink
    // all visible"). Products already in the asked-for state are skipped,
    // and the change is one audit entry naming the product codes.
    @Transactional
    public Change change(UUID supplierId, Collection<UUID> link, Collection<UUID> unlink, UUID actorUserId) {
        PharmacySupplier supplier = supplierService.get(supplierId);
        Set<UUID> current = supplierProductRepository.findBySupplierId(supplierId).stream()
                .map(PharmacySupplierProduct::getProductId).collect(Collectors.toSet());
        List<UUID> toLink = link == null ? List.of()
                : link.stream().distinct().filter(id -> !current.contains(id)).toList();
        List<UUID> toUnlink = unlink == null ? List.of()
                : unlink.stream().distinct().filter(current::contains).toList();
        if (!toLink.isEmpty() && !supplier.isActive()) {
            throw new InvalidSupplierStateException("\"" + supplier.getName()
                    + "\" is inactive. Make it active before linking products to it.");
        }
        List<String> linkedCodes = new ArrayList<>();
        for (PharmacyProduct product : productRepository.findAllById(toLink)) {
            supplierProductRepository.save(new PharmacySupplierProduct(supplierId, product.getId(), clock.instant()));
            linkedCodes.add(product.getCode());
        }
        if (linkedCodes.size() != toLink.size()) {
            throw new PharmacyProductNotFoundException();
        }
        List<String> unlinkedCodes = new ArrayList<>();
        for (UUID productId : toUnlink) {
            supplierProductRepository.deleteById(new PharmacySupplierProduct.Key(supplierId, productId));
        }
        productRepository.findAllById(toUnlink).forEach(product -> unlinkedCodes.add(product.getCode()));
        if (!linkedCodes.isEmpty() || !toUnlink.isEmpty()) {
            auditLogService.append(actorUserId, supplier.getFacilityId(), "SUPPLIER_PRODUCTS_CHANGED",
                    "PharmacySupplier", supplierId.toString(), null, AuditDetails.of("supplier", supplier.getName(),
                            "linked", linkedCodes.isEmpty() ? null : String.join(", ", linkedCodes.stream().sorted().toList()),
                            "unlinked", unlinkedCodes.isEmpty() ? null : String.join(", ", unlinkedCodes.stream().sorted().toList())));
        }
        return new Change(linkedCodes.size(), toUnlink.size());
    }

    // Logged against the supplier and its clinic.
    private void audit(UUID actorUserId, String action, PharmacySupplier supplier, UUID productId,
                       String productCode) {
        auditLogService.append(actorUserId, supplier.getFacilityId(), action, "PharmacySupplier",
                supplier.getId().toString(), null,
                AuditDetails.of("supplier", supplier.getName(), "productCode", productCode, "productId", productId));
    }
}
