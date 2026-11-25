package co.ehealth.platform.pharmacy.purchasing;

import co.ehealth.platform.core.audit.AuditDetails;
import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.facility.FacilityAccess;
import co.ehealth.platform.pharmacy.Rands;
import co.ehealth.platform.pharmacy.purchasing.PurchaseOrder.Person;
import co.ehealth.platform.pharmacy.stock.PharmacyValidationException;
import co.ehealth.platform.pharmacy.stock.StaleRecordException;
import co.ehealth.platform.pharmacy.supplier.PharmacySupplier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.UUID;

// Posting sends an approved order to the supplier; from then on deliveries are
// due. Emailing the supplier is a choice made on each order (off unless asked).
@Service
public class PurchaseOrderPostService {

    private final PurchaseOrderRepository orderRepository;
    private final FacilityAccess facilityAccess;
    private final PurchaseOrderChecks checks;
    private final PurchaseOrderHistory history;
    private final PurchaseOrderNotifier notifier;
    private final AuditLogService auditLogService;
    private final Clock clock;

    PurchaseOrderPostService(PurchaseOrderRepository orderRepository, FacilityAccess facilityAccess,
                             PurchaseOrderChecks checks, PurchaseOrderHistory history,
                             PurchaseOrderNotifier notifier, AuditLogService auditLogService, Clock clock) {
        this.orderRepository = orderRepository;
        this.facilityAccess = facilityAccess;
        this.checks = checks;
        this.history = history;
        this.notifier = notifier;
        this.auditLogService = auditLogService;
        this.clock = clock;
    }

    @Transactional
    public PurchaseOrder post(UUID id, boolean emailSupplier, Long expectedVersion, Person actor) {
        PurchaseOrder order = orderRepository.findByIdForUpdate(id).orElseThrow(PurchaseOrderNotFoundException::new);
        facilityAccess.require(actor.id(), order.getFacilityId());
        StaleRecordException.check(expectedVersion, order.getVersion(), "purchase order");
        PharmacySupplier supplier = checks.requirePostable(order);
        String emailTo = emailSupplier ? supplierEmail(supplier) : null;
        order.post(actor, emailTo, clock.instant());
        orderRepository.save(order);
        history.record(order.getId(), PurchaseOrderEvent.Kind.POSTED, actor.name(),
                emailTo == null ? "Not emailed to the supplier" : null);
        auditLogService.append(actor.id(), order.getFacilityId(), "PURCHASE_ORDER_POSTED", "PurchaseOrder",
                order.getId().toString(), null, AuditDetails.of("number", order.getNumber(),
                        "supplier", supplier.getName(), "emailedSupplier", emailTo != null,
                        "value", Rands.format(order.total())));
        if (emailTo != null) {
            notifier.toSupplier(order, supplier, emailTo);
        }
        return order;
    }

    private static String supplierEmail(PharmacySupplier supplier) {
        String email = supplier.getEmail();
        if (email == null || email.isBlank()) {
            throw new PharmacyValidationException(supplier.getName()
                    + " has no email address. Add one on the supplier, or post without emailing.");
        }
        return email.trim();
    }
}
