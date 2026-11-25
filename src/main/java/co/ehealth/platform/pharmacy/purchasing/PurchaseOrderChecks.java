package co.ehealth.platform.pharmacy.purchasing;

import co.ehealth.platform.pharmacy.demander.CostCentre;
import co.ehealth.platform.pharmacy.demander.CostCentreRepository;
import co.ehealth.platform.pharmacy.purchasing.PurchaseOrderProducts.ProductFacts;
import co.ehealth.platform.pharmacy.stock.PharmacyValidationException;
import co.ehealth.platform.pharmacy.supplier.PharmacySupplier;
import co.ehealth.platform.pharmacy.supplier.SupplierService;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

// What must still hold for an order to go forward. A supplier, account or
// product can be switched off while an order waits, so each step checks what
// it depends on, and says what to do instead (an order can be cancelled until
// it is posted, so none of these is a dead end).
@Component
class PurchaseOrderChecks {

    private final SupplierService supplierService;
    private final CostCentreRepository costCentreRepository;
    private final PurchaseOrderProducts products;

    PurchaseOrderChecks(SupplierService supplierService, CostCentreRepository costCentreRepository,
                        PurchaseOrderProducts products) {
        this.supplierService = supplierService;
        this.costCentreRepository = costCentreRepository;
        this.products = products;
    }

    /** Active, and either the clinic's own supplier or one shared by every clinic. */
    PharmacySupplier orderableSupplier(UUID supplierId, UUID facilityId) {
        if (supplierId == null) {
            throw new PharmacyValidationException("Choose the supplier.");
        }
        PharmacySupplier supplier = supplierService.get(supplierId);
        if (!supplier.isActive()) {
            throw new PharmacyValidationException(supplier.getName()
                    + " is inactive, so it can't receive new orders. Choose another supplier.");
        }
        if (supplier.getFacilityId() != null && !supplier.getFacilityId().equals(facilityId)) {
            throw new PharmacyValidationException(supplier.getName()
                    + " supplies another clinic. Choose one of this clinic's suppliers.");
        }
        return supplier;
    }

    /** One of the clinic's active accounts, or null when none is given. */
    UUID account(UUID costCentreId, UUID facilityId) {
        if (costCentreId == null) {
            return null;
        }
        CostCentre account = costCentreRepository.findById(costCentreId)
                .orElseThrow(() -> new PharmacyValidationException("That account no longer exists. Choose another."));
        if (!account.getFacilityId().equals(facilityId) || !account.isActive()) {
            throw new PharmacyValidationException("Choose one of this clinic's active accounts.");
        }
        return account.getId();
    }

    /**
     * Before sending for approval: supplier, account and every product still
     * in use, and a reason on every line that takes the clinic above its
     * maximum, judged against stock levels now.
     */
    void requireSendable(PurchaseOrder order) {
        orderableSupplier(order.getSupplierId(), order.getFacilityId());
        account(order.getCostCentreId(), order.getFacilityId());
        Map<UUID, ProductFacts> facts = requireActiveProducts(order, line -> true,
                "Remove it from the order, then send it.");
        for (PurchaseOrderLine line : order.getLines()) {
            ProductFacts product = facts.get(line.getProductId());
            if (line.getAboveMaxReason() == null
                    && PurchaseOrderRules.takesAboveMaximum(product.levels(), line.getPacks(), line.getPackSize())) {
                int packs = line.getPacks();
                throw new PharmacyValidationException(packs + (packs == 1 ? " pack of " : " packs of ")
                        + product.name() + " takes the clinic above its maximum of " + product.levels().maximum()
                        + " units. Give a reason on the line, or order less.");
            }
        }
    }

    /**
     * Before the approver's choices are applied (checked first, so nothing half
     * approved is ever written): supplier, account, and every product being
     * approved still in use. A line with no choice yet counts as approved; the
     * order itself refuses it.
     */
    void requireApprovable(PurchaseOrder order, Map<UUID, Integer> approvedPacksByLine) {
        orderableSupplier(order.getSupplierId(), order.getFacilityId());
        account(order.getCostCentreId(), order.getFacilityId());
        requireActiveProducts(order, line -> {
            Integer packs = approvedPacksByLine.get(line.getId());
            return packs == null || packs > 0;
        }, "Approve 0 packs of it, or decline the order.");
    }

    /** Before posting: the supplier can still receive orders. */
    PharmacySupplier requirePostable(PurchaseOrder order) {
        PharmacySupplier supplier = supplierService.get(order.getSupplierId());
        if (!supplier.isActive()) {
            throw new PharmacyValidationException(supplier.getName()
                    + " is inactive, so this order can't be posted. Cancel it and raise a new one with another supplier.");
        }
        return supplier;
    }

    private Map<UUID, ProductFacts> requireActiveProducts(PurchaseOrder order, Predicate<PurchaseOrderLine> going,
                                                          String whatToDo) {
        Map<UUID, ProductFacts> facts = products.facts(order.getFacilityId(),
                order.getLines().stream().map(PurchaseOrderLine::getProductId).toList(), order.getId());
        for (PurchaseOrderLine line : order.getLines()) {
            ProductFacts product = facts.get(line.getProductId());
            if (going.test(line) && (product == null || !product.active())) {
                String name = product == null ? "A product on this order" : product.name();
                throw new PharmacyValidationException(name + " is no longer active in the catalogue. " + whatToDo);
            }
        }
        return facts;
    }
}
