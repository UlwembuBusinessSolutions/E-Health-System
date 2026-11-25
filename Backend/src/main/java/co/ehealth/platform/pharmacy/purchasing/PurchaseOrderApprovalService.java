package co.ehealth.platform.pharmacy.purchasing;

import co.ehealth.platform.core.audit.AuditDetails;
import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.facility.FacilityAccess;
import co.ehealth.platform.pharmacy.NotLicensedException;
import co.ehealth.platform.pharmacy.Rands;
import co.ehealth.platform.pharmacy.purchasing.PurchaseOrder.Person;
import co.ehealth.platform.pharmacy.purchasing.PurchaseOrderApprovers.DecisionRight;
import co.ehealth.platform.pharmacy.stock.PharmacyValidationException;
import co.ehealth.platform.pharmacy.stock.StaleRecordException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

// The approver's decision on an order waiting for approval: approve it line by
// line with the voucher, or decline it with a reason. Who may decide is
// PurchaseOrderApprovers' rule.
@Service
public class PurchaseOrderApprovalService {

    public record LineDecision(UUID lineId, Integer approvedPacks) {
    }

    private final PurchaseOrderRepository orderRepository;
    private final FacilityAccess facilityAccess;
    private final PurchaseOrderApprovers approvers;
    private final PurchaseOrderChecks checks;
    private final PurchaseOrderHistory history;
    private final PurchaseOrderNotifier notifier;
    private final AuditLogService auditLogService;
    private final Clock clock;

    PurchaseOrderApprovalService(PurchaseOrderRepository orderRepository, FacilityAccess facilityAccess,
                                 PurchaseOrderApprovers approvers, PurchaseOrderChecks checks,
                                 PurchaseOrderHistory history, PurchaseOrderNotifier notifier,
                                 AuditLogService auditLogService, Clock clock) {
        this.orderRepository = orderRepository;
        this.facilityAccess = facilityAccess;
        this.approvers = approvers;
        this.checks = checks;
        this.history = history;
        this.notifier = notifier;
        this.auditLogService = auditLogService;
        this.clock = clock;
    }

    @Transactional
    public PurchaseOrder approve(UUID id, String voucherNumber, List<LineDecision> decisions, Long expectedVersion,
                                 Person actor) {
        PurchaseOrder order = loadForDecision(id, expectedVersion, actor);
        String voucher = PurchaseOrderRules.voucher(voucherNumber);
        if (voucher != null && orderRepository.voucherTaken(voucher, order.getId())) {
            throw new PharmacyValidationException("Voucher " + voucher + " is already used on another order.");
        }
        Map<UUID, Integer> approvedPacks = approvedPacks(decisions);
        checks.requireApprovable(order, approvedPacks);
        order.approve(approvedPacks, voucher, actor, clock.instant());
        PurchaseOrderWrites.saveNow(orderRepository, order);
        long approvedLines = order.getLines().stream().filter(line -> line.effectivePacks() > 0).count();
        String summary = approvedLines + " of " + order.getLines().size()
                + (order.getLines().size() == 1 ? " line · " : " lines · ") + Rands.format(order.total());
        history.record(order.getId(), PurchaseOrderEvent.Kind.APPROVED, actor.name(), summary);
        auditLogService.append(actor.id(), order.getFacilityId(), "PURCHASE_ORDER_APPROVED", "PurchaseOrder",
                order.getId().toString(), null, AuditDetails.of("number", order.getNumber(), "voucher", voucher,
                        "approvedLines", approvedLines, "value", Rands.format(order.total())));
        notifier.approved(order);
        return order;
    }

    @Transactional
    public PurchaseOrder decline(UUID id, String reason, Long expectedVersion, Person actor) {
        String cleanReason = PurchaseOrderRules.text(reason, 500, "The reason");
        if (cleanReason == null) {
            throw new PharmacyValidationException("Give a reason for declining, so the person who raised it knows.");
        }
        PurchaseOrder order = loadForDecision(id, expectedVersion, actor);
        order.decline(cleanReason, actor, clock.instant());
        orderRepository.save(order);
        history.record(order.getId(), PurchaseOrderEvent.Kind.DECLINED, actor.name(), cleanReason);
        auditLogService.append(actor.id(), order.getFacilityId(), "PURCHASE_ORDER_DECLINED", "PurchaseOrder",
                order.getId().toString(), null, AuditDetails.of("number", order.getNumber()));
        notifier.declined(order);
        return order;
    }

    private PurchaseOrder loadForDecision(UUID id, Long expectedVersion, Person actor) {
        PurchaseOrder order = orderRepository.findByIdForUpdate(id).orElseThrow(PurchaseOrderNotFoundException::new);
        facilityAccess.require(actor.id(), order.getFacilityId());
        StaleRecordException.check(expectedVersion, order.getVersion(), "purchase order");
        DecisionRight right = approvers.decisionRight(order, actor.id());
        if (!right.allowed()) {
            throw new NotLicensedException(right.reason());
        }
        return order;
    }

    private static Map<UUID, Integer> approvedPacks(List<LineDecision> decisions) {
        Map<UUID, Integer> packs = new HashMap<>();
        for (LineDecision decision : decisions == null ? List.<LineDecision>of() : decisions) {
            if (decision == null || decision.lineId() == null || decision.approvedPacks() == null) {
                throw new PharmacyValidationException("Give an approved number of packs for every line.");
            }
            packs.put(decision.lineId(), decision.approvedPacks());
        }
        return packs;
    }
}
