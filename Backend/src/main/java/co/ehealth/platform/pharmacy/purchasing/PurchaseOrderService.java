package co.ehealth.platform.pharmacy.purchasing;

import co.ehealth.platform.core.audit.AuditDetails;
import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.facility.Facility;
import co.ehealth.platform.facility.FacilityAccess;
import co.ehealth.platform.facility.FacilityNotFoundException;
import co.ehealth.platform.facility.FacilityRepository;
import co.ehealth.platform.pharmacy.Rands;
import co.ehealth.platform.pharmacy.demander.CostCentreService;
import co.ehealth.platform.pharmacy.purchasing.PurchaseOrder.Header;
import co.ehealth.platform.pharmacy.purchasing.PurchaseOrder.LineInput;
import co.ehealth.platform.pharmacy.purchasing.PurchaseOrder.Person;
import co.ehealth.platform.pharmacy.purchasing.PurchaseOrderProducts.ProductFacts;
import co.ehealth.platform.pharmacy.stock.PharmacyValidationException;
import co.ehealth.platform.pharmacy.stock.StaleRecordException;
import co.ehealth.platform.pharmacy.supplier.PharmacySupplier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

// Raising and changing purchase orders: create, edit a draft, send it for
// approval, cancel. Lines are priced and sized from the catalogue here, never
// from the browser, and checked against the clinic's stock levels: ordering
// past the clinic's maximum needs a reason before it is sent for approval
// (Tshwane blocks it outright, which traps products that have no maximum). A
// draft is unfinished work, so it saves without one; the Reorder sheet can
// always make a draft.
//
// A draft belongs to the person who raised it: only they change it or send it
// for approval, so whoever sent an order is always the person who can't
// approve it. Cancelling is also open to anyone who could approve it, so an
// abandoned order can be cleared away.
@Service
public class PurchaseOrderService {

    public record SaveCommand(UUID requestId, UUID facilityId, UUID supplierId, OrderType orderType,
                              UUID costCentreId, String voucherNumber, LocalDate expectedDelivery,
                              BigDecimal charges, String notes, List<LineCommand> lines) {
    }

    public record LineCommand(UUID productId, Integer packs, String aboveMaxReason) {
    }

    private final PurchaseOrderRepository orderRepository;
    private final PurchaseOrderProducts products;
    private final PurchaseOrderChecks checks;
    private final PurchaseOrderApprovers approvers;
    private final FacilityRepository facilityRepository;
    private final FacilityAccess facilityAccess;
    private final CostCentreService costCentreService;
    private final PurchaseOrderHistory history;
    private final PurchaseOrderNotifier notifier;
    private final AuditLogService auditLogService;
    private final Clock clock;

    PurchaseOrderService(PurchaseOrderRepository orderRepository, PurchaseOrderProducts products,
                         PurchaseOrderChecks checks, PurchaseOrderApprovers approvers,
                         FacilityRepository facilityRepository, FacilityAccess facilityAccess,
                         CostCentreService costCentreService, PurchaseOrderHistory history,
                         PurchaseOrderNotifier notifier, AuditLogService auditLogService, Clock clock) {
        this.orderRepository = orderRepository;
        this.products = products;
        this.checks = checks;
        this.approvers = approvers;
        this.facilityRepository = facilityRepository;
        this.facilityAccess = facilityAccess;
        this.costCentreService = costCentreService;
        this.history = history;
        this.notifier = notifier;
        this.auditLogService = auditLogService;
        this.clock = clock;
    }

    /** A retried request (same request id) returns the order the first attempt made. */
    @Transactional
    public PurchaseOrder create(SaveCommand command, boolean submit, Person actor) {
        facilityAccess.require(actor.id(), command.facilityId());
        if (command.requestId() != null) {
            var earlier = orderRepository.findByRequestId(command.requestId());
            if (earlier.isPresent()) {
                return earlier.get();
            }
        }
        Facility clinic = openClinic(command.facilityId());
        PharmacySupplier supplier = checks.orderableSupplier(command.supplierId(), clinic.getId());
        PurchaseOrder order = new PurchaseOrder(nextNumber(), clinic.getId(), supplier.getId(), command.requestId(),
                header(command, clinic, null), priceLines(clinic.getId(), command.lines(), null), actor,
                clock.instant());
        PurchaseOrderWrites.saveNow(orderRepository, order);
        history.record(order.getId(), PurchaseOrderEvent.Kind.CREATED, actor.name(), summary(order));
        audit(actor, order, "PURCHASE_ORDER_CREATED", "supplier", supplier.getName());
        if (submit) {
            submit(order, actor);
        }
        return order;
    }

    @Transactional
    public PurchaseOrder update(UUID id, SaveCommand command, boolean submit, Long expectedVersion, Person actor) {
        PurchaseOrder order = loadOwnDraft(id, expectedVersion, actor, "change");
        if (command.facilityId() != null && !command.facilityId().equals(order.getFacilityId())) {
            throw new PharmacyValidationException("An order's clinic can't change. Cancel it and raise a new one.");
        }
        Facility clinic = openClinic(order.getFacilityId());
        PharmacySupplier supplier = checks.orderableSupplier(command.supplierId(), clinic.getId());
        boolean changed = order.editDraft(supplier.getId(), header(command, clinic, order.getId()),
                priceLines(clinic.getId(), command.lines(), order.getId()), clock.instant());
        if (changed) {
            PurchaseOrderWrites.saveNow(orderRepository, order);
            history.record(order.getId(), PurchaseOrderEvent.Kind.EDITED, actor.name(), summary(order));
            audit(actor, order, "PURCHASE_ORDER_UPDATED", "supplier", supplier.getName());
        }
        if (submit) {
            submit(order, actor);
        }
        return order;
    }

    @Transactional
    public PurchaseOrder submit(UUID id, Long expectedVersion, Person actor) {
        PurchaseOrder order = loadOwnDraft(id, expectedVersion, actor, "send");
        openClinic(order.getFacilityId());
        submit(order, actor);
        return order;
    }

    @Transactional
    public PurchaseOrder cancel(UUID id, String reason, Long expectedVersion, Person actor) {
        PurchaseOrder order = load(id, expectedVersion, actor);
        if (!order.getCreatedBy().equals(actor.id()) && !approvers.decisionRight(order, actor.id()).allowed()) {
            throw new PurchaseOrderForbiddenException("Only " + order.getCreatedByName()
                    + ", who raised this order, or a pharmacist who can approve it can cancel it.");
        }
        String cleanReason = PurchaseOrderRules.text(reason, 500, "The reason");
        boolean wasWaiting = order.getStatus() == PurchaseOrderStatus.PENDING_APPROVAL;
        order.cancel(cleanReason, actor, clock.instant());
        orderRepository.save(order);
        history.record(order.getId(), PurchaseOrderEvent.Kind.CANCELLED, actor.name(), cleanReason);
        audit(actor, order, "PURCHASE_ORDER_CANCELLED", "reason", cleanReason == null ? "" : cleanReason);
        if (wasWaiting) {
            notifier.withdrawn(order);
        }
        return order;
    }

    private void submit(PurchaseOrder order, Person actor) {
        checks.requireSendable(order);
        order.submit(costCentreService.requiresCostCentre(order.getFacilityId()), clock.instant());
        orderRepository.save(order);
        history.record(order.getId(), PurchaseOrderEvent.Kind.SUBMITTED, actor.name(), null);
        audit(actor, order, "PURCHASE_ORDER_SUBMITTED", "value", Rands.format(order.total()));
        notifier.submitted(order);
    }

    private PurchaseOrder load(UUID id, Long expectedVersion, Person actor) {
        PurchaseOrder order = orderRepository.findById(id).orElseThrow(PurchaseOrderNotFoundException::new);
        facilityAccess.require(actor.id(), order.getFacilityId());
        StaleRecordException.check(expectedVersion, order.getVersion(), "purchase order");
        return order;
    }

    private PurchaseOrder loadOwnDraft(UUID id, Long expectedVersion, Person actor, String what) {
        PurchaseOrder order = load(id, expectedVersion, actor);
        if (!order.getCreatedBy().equals(actor.id())) {
            throw new PurchaseOrderForbiddenException("Only " + order.getCreatedByName()
                    + ", who raised this order, can " + what + " it.");
        }
        return order;
    }

    private Facility openClinic(UUID facilityId) {
        Facility facility = facilityRepository.findById(facilityId).orElseThrow(FacilityNotFoundException::new);
        if (!facility.isActive()) {
            throw new PharmacyValidationException(facility.getName() + " is closed, so it can't place orders.");
        }
        return facility;
    }

    private Header header(SaveCommand command, Facility clinic, UUID orderId) {
        return new Header(command.orderType(), checks.account(command.costCentreId(), clinic.getId()),
                voucher(command.voucherNumber(), orderId), expectedDelivery(command.expectedDelivery(), clinic),
                PurchaseOrderRules.charges(command.charges()),
                PurchaseOrderRules.text(command.notes(), 1000, "Notes"));
    }

    // Vouchers are unique across the organisation, so this looks at every
    // clinic's orders, not only the ones this person can see.
    private String voucher(String raw, UUID orderId) {
        String voucher = PurchaseOrderRules.voucher(raw);
        if (voucher != null && orderRepository.voucherTaken(voucher, orderId)) {
            throw new PharmacyValidationException("Voucher " + voucher + " is already used on another order.");
        }
        return voucher;
    }

    /** "Today" is the clinic's today, not the server's (UTC) one. */
    private LocalDate expectedDelivery(LocalDate date, Facility clinic) {
        LocalDate today = LocalDate.now(clock.withZone(ZoneId.of(clinic.getTimezone())));
        if (date != null && date.isBefore(today)) {
            throw new PharmacyValidationException("The expected delivery date can't be in the past.");
        }
        return date;
    }

    private List<LineInput> priceLines(UUID facilityId, List<LineCommand> commands, UUID orderId) {
        if (commands == null || commands.isEmpty()) {
            throw new PharmacyValidationException("Add at least one product to the order.");
        }
        Set<UUID> seen = new HashSet<>();
        for (LineCommand command : commands) {
            if (command == null || command.productId() == null) {
                throw new PharmacyValidationException("Every line needs a product.");
            }
            if (!seen.add(command.productId())) {
                throw new PharmacyValidationException(
                        "A product can only appear once on an order. Combine the lines into one.");
            }
        }
        Map<UUID, ProductFacts> facts = products.facts(facilityId, seen, orderId);
        List<LineInput> lines = new ArrayList<>(commands.size());
        for (LineCommand command : commands) {
            lines.add(priceLine(command, facts.get(command.productId())));
        }
        return lines;
    }

    private static LineInput priceLine(LineCommand command, ProductFacts product) {
        if (product == null) {
            throw new PharmacyValidationException("One of the products on this order no longer exists. Remove it.");
        }
        if (!product.active()) {
            throw new PharmacyValidationException(product.name()
                    + " is no longer active in the catalogue. Remove it from the order.");
        }
        int packs = command.packs() == null ? 0 : command.packs();
        PurchaseOrderRules.requirePacks(packs, product.name());
        PurchaseOrderRules.requireCountableUnits(packs, product.unitsPerPack(), product.name());
        // Kept only while the line is above the maximum; sending for approval requires it then.
        String reason = PurchaseOrderRules.takesAboveMaximum(product.levels(), packs, product.unitsPerPack())
                ? PurchaseOrderRules.text(command.aboveMaxReason(), 300, "The reason")
                : null;
        return new LineInput(product.id(), packs, product.unitsPerPack(), product.packCost(), reason);
    }

    private String nextNumber() {
        return String.format("PO-%06d", orderRepository.nextOrderNumberValue());
    }

    private static String summary(PurchaseOrder order) {
        int lines = order.getLines().size();
        return lines + (lines == 1 ? " line · " : " lines · ") + Rands.format(order.total());
    }

    private void audit(Person actor, PurchaseOrder order, String action, String key, Object value) {
        auditLogService.append(actor.id(), order.getFacilityId(), action, "PurchaseOrder", order.getId().toString(),
                null, AuditDetails.of("number", order.getNumber(), "status", order.getStatus().name(),
                        "lines", order.getLines().size(), "value", Rands.format(order.total()), key, value));
    }
}
