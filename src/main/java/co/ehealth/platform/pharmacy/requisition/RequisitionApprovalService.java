package co.ehealth.platform.pharmacy.requisition;

import co.ehealth.platform.core.audit.AuditDetails;
import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.identity.StaffService;
import co.ehealth.platform.pharmacy.NotLicensedException;
import co.ehealth.platform.pharmacy.Rands;
import co.ehealth.platform.pharmacy.demander.Demander;
import co.ehealth.platform.pharmacy.demander.DemanderService;
import co.ehealth.platform.pharmacy.requisition.Requisition.Approval;
import co.ehealth.platform.pharmacy.requisition.Requisition.Person;
import co.ehealth.platform.pharmacy.stock.PharmacyProduct;
import co.ehealth.platform.pharmacy.stock.PharmacyProductRepository;
import co.ehealth.platform.pharmacy.stock.PharmacyValidationException;
import co.ehealth.platform.pharmacy.stock.StaleRecordException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

// The pharmacist's decision on a submitted requisition: approve it, line by
// line, or decline it with a reason. When the demander needs pharmacist
// authorisation, the decision must come from a pharmacist with a current SAPC
// registration who did not raise the requisition (Tshwane lets the requester
// approve their own).
@Service
public class RequisitionApprovalService {

    private final RequisitionRepository requisitionRepository;
    private final DemanderService demanderService;
    private final PharmacyProductRepository productRepository;
    private final StaffService staffService;
    private final RequisitionHistory history;
    private final RequisitionNotifier notifier;
    private final AuditLogService auditLogService;
    private final Clock clock;

    public RequisitionApprovalService(RequisitionRepository requisitionRepository, DemanderService demanderService,
                                      PharmacyProductRepository productRepository, StaffService staffService,
                                      RequisitionHistory history, RequisitionNotifier notifier,
                                      AuditLogService auditLogService, Clock clock) {
        this.requisitionRepository = requisitionRepository;
        this.demanderService = demanderService;
        this.productRepository = productRepository;
        this.staffService = staffService;
        this.history = history;
        this.notifier = notifier;
        this.auditLogService = auditLogService;
        this.clock = clock;
    }

    public record LineDecision(UUID lineId, Integer quantity, String note) {
    }

    /** Whether this person may approve or decline; reason says why not. */
    public record DecisionRight(boolean allowed, String reason) {
    }

    public DecisionRight decisionRight(Requisition requisition, Demander demander, UUID actorId) {
        if (!demander.details().requireAuthorisation()) {
            return new DecisionRight(true, null);
        }
        if (requisition.getRequestedBy().equals(actorId)) {
            return new DecisionRight(false, "You raised this requisition, so another pharmacist must approve it.");
        }
        if (!staffService.getLicenseStatus(actorId).canDispense()) {
            return new DecisionRight(false, "Only a pharmacist with a current SAPC registration can approve "
                    + demander.getName() + "'s requisitions.");
        }
        return new DecisionRight(true, null);
    }

    @Transactional
    public Requisition approve(UUID id, List<LineDecision> decisions, Long expectedVersion, Person actor) {
        Requisition requisition = load(id, expectedVersion);
        Demander demander = demanderService.get(requisition.getDemanderId());
        requireRight(requisition, demander, actor);
        requisition.approve(approvals(decisions), actor, clock.instant());
        requisitionRepository.save(requisition);

        long approvedLines = requisition.getLines().stream().filter(l -> l.getApprovedQuantity() > 0).count();
        String summary = approvedLines + " of " + requisition.getLines().size()
                + (requisition.getLines().size() == 1 ? " line · " : " lines · ")
                + Rands.format(requisition.value());
        history.record(requisition.getId(), RequisitionEvent.Kind.APPROVED, actor.name(), summary);
        auditLogService.append(actor.id(), requisition.getFacilityId(), "REQUISITION_APPROVED", "Requisition",
                requisition.getId().toString(), null, AuditDetails.of("number", requisition.getNumber(),
                        "demander", demander.getName(), "approvedLines", approvedLines,
                        "value", Rands.format(requisition.value())));
        notifier.approved(requisition, RequisitionNotifier.Ward.of(demander), productNames(requisition));
        return requisition;
    }

    @Transactional
    public Requisition decline(UUID id, String reason, Long expectedVersion, Person actor) {
        String cleanReason = RequisitionInput.text(reason, 500, "The reason");
        if (cleanReason == null) {
            throw new PharmacyValidationException("Please give the ward a reason for declining.");
        }
        Requisition requisition = load(id, expectedVersion);
        Demander demander = demanderService.get(requisition.getDemanderId());
        requireRight(requisition, demander, actor);
        requisition.decline(cleanReason, actor, clock.instant());
        requisitionRepository.save(requisition);
        history.record(requisition.getId(), RequisitionEvent.Kind.DECLINED, actor.name(), cleanReason);
        auditLogService.append(actor.id(), requisition.getFacilityId(), "REQUISITION_DECLINED", "Requisition",
                requisition.getId().toString(), null, AuditDetails.of("number", requisition.getNumber(),
                        "demander", demander.getName()));
        notifier.declined(requisition, RequisitionNotifier.Ward.of(demander));
        return requisition;
    }

    private Requisition load(UUID id, Long expectedVersion) {
        Requisition requisition = requisitionRepository.findById(id).orElseThrow(RequisitionNotFoundException::new);
        StaleRecordException.check(expectedVersion, requisition.getVersion(), "requisition");
        return requisition;
    }

    private void requireRight(Requisition requisition, Demander demander, Person actor) {
        DecisionRight right = decisionRight(requisition, demander, actor.id());
        if (!right.allowed()) {
            throw new NotLicensedException(right.reason());
        }
    }

    private static Map<UUID, Approval> approvals(List<LineDecision> decisions) {
        Map<UUID, Approval> approvals = new HashMap<>();
        for (LineDecision decision : decisions == null ? List.<LineDecision>of() : decisions) {
            if (decision == null || decision.lineId() == null || decision.quantity() == null) {
                throw new PharmacyValidationException("Give an approved quantity for every line.");
            }
            approvals.put(decision.lineId(), new Approval(decision.quantity(),
                    RequisitionInput.text(decision.note(), 300, "A note to the ward")));
        }
        return approvals;
    }

    private Map<UUID, String> productNames(Requisition requisition) {
        return productRepository.findAllById(requisition.getLines().stream().map(RequisitionLine::getProductId).toList())
                .stream().collect(Collectors.toMap(PharmacyProduct::getId, PharmacyProduct::getDisplayName));
    }
}
