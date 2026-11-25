package co.ehealth.platform.pharmacy.requisition;

import co.ehealth.platform.core.audit.AuditDetails;
import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.core.tenant.ModuleCode;
import co.ehealth.platform.identity.PermissionLevel;
import co.ehealth.platform.identity.PermissionService;
import co.ehealth.platform.pharmacy.Rands;
import co.ehealth.platform.pharmacy.catalogue.ProductUnitCosts;
import co.ehealth.platform.pharmacy.demander.Demander;
import co.ehealth.platform.pharmacy.demander.DemanderDetails;
import co.ehealth.platform.pharmacy.demander.DemanderProduct;
import co.ehealth.platform.pharmacy.demander.DemanderProductRepository;
import co.ehealth.platform.pharmacy.demander.DemanderService;
import co.ehealth.platform.pharmacy.requisition.Requisition.Header;
import co.ehealth.platform.pharmacy.requisition.Requisition.Person;
import co.ehealth.platform.pharmacy.requisition.Requisition.Placement;
import co.ehealth.platform.pharmacy.requisition.Requisition.PricedLine;
import co.ehealth.platform.pharmacy.stock.PharmacyProduct;
import co.ehealth.platform.pharmacy.stock.PharmacyProductRepository;
import co.ehealth.platform.pharmacy.stock.PharmacyValidationException;
import co.ehealth.platform.pharmacy.stock.StaleRecordException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

// The requester's side: save a draft, submit it for approval, or cancel it
// before it is decided. Submitting applies the demander's requisition rules
// (RequisitionPolicy) and emails the clinic's pharmacists.
@Service
public class RequisitionService {

    private final RequisitionRepository requisitionRepository;
    private final DemanderService demanderService;
    private final DemanderProductRepository demanderProductRepository;
    private final PharmacyProductRepository productRepository;
    private final ProductUnitCosts unitCosts;
    private final RequisitionHistory history;
    private final RequisitionNotifier notifier;
    private final AuditLogService auditLogService;
    private final PermissionService permissionService;
    private final Clock clock;

    public RequisitionService(RequisitionRepository requisitionRepository, DemanderService demanderService,
                              DemanderProductRepository demanderProductRepository,
                              PharmacyProductRepository productRepository, ProductUnitCosts unitCosts,
                              RequisitionHistory history, RequisitionNotifier notifier,
                              AuditLogService auditLogService, PermissionService permissionService, Clock clock) {
        this.requisitionRepository = requisitionRepository;
        this.demanderService = demanderService;
        this.demanderProductRepository = demanderProductRepository;
        this.productRepository = productRepository;
        this.unitCosts = unitCosts;
        this.history = history;
        this.notifier = notifier;
        this.auditLogService = auditLogService;
        this.permissionService = permissionService;
        this.clock = clock;
    }

    public Requisition get(UUID id) {
        return requisitionRepository.findById(id).orElseThrow(RequisitionNotFoundException::new);
    }

    @Transactional
    public Requisition create(RequisitionInput input, boolean submit, Person actor) {
        RequisitionInput clean = input.clean(today());
        Demander demander = activeDemander(clean.demanderId());
        List<PricedLine> lines = price(clean.lines());
        Instant now = clock.instant();
        String number = String.format("RQ-%06d", requisitionRepository.nextNumberValue());
        Requisition requisition = new Requisition(number, demander.getFacilityId(), demander.getId(),
                placement(demander), header(clean, clean.offScheduleReason()), actor, now);
        requisition.editDraft(header(clean, clean.offScheduleReason()), placement(demander), lines, now);
        if (submit) {
            submit(requisition, demander, clean, lines, now);
        }
        requisitionRepository.save(requisition);
        history.record(requisition.getId(), RequisitionEvent.Kind.CREATED, actor.name(), null);
        afterSave(requisition, demander, actor, submit, "REQUISITION_CREATED");
        return requisition;
    }

    // Saving a draft that has not changed writes nothing.
    @Transactional
    public Requisition update(UUID id, RequisitionInput input, boolean submit, Long expectedVersion, Person actor) {
        Requisition requisition = get(id);
        StaleRecordException.check(expectedVersion, requisition.getVersion(), "requisition");
        requireRequesterOrManager(requisition, actor);
        RequisitionInput clean = input.clean(today());
        if (!requisition.getDemanderId().equals(clean.demanderId())) {
            throw new PharmacyValidationException("A requisition's demander can't be changed. Start a new requisition"
                    + " for the other demander.");
        }
        Demander demander = activeDemander(clean.demanderId());
        if (!submit && snapshot(requisition).equals(snapshot(clean))) {
            return requisition;
        }
        List<PricedLine> lines = price(clean.lines());
        Instant now = clock.instant();
        requisition.editDraft(header(clean, clean.offScheduleReason()), placement(demander), lines, now);
        if (submit) {
            submit(requisition, demander, clean, lines, now);
        }
        requisitionRepository.save(requisition);
        afterSave(requisition, demander, actor, submit, "REQUISITION_DRAFT_SAVED");
        return requisition;
    }

    @Transactional
    public Requisition cancel(UUID id, Long expectedVersion, Person actor) {
        Requisition requisition = get(id);
        StaleRecordException.check(expectedVersion, requisition.getVersion(), "requisition");
        requireRequesterOrManager(requisition, actor);
        requisition.cancel(clock.instant());
        requisitionRepository.save(requisition);
        history.record(requisition.getId(), RequisitionEvent.Kind.CANCELLED, actor.name(), null);
        auditLogService.append(actor.id(), requisition.getFacilityId(), "REQUISITION_CANCELLED", "Requisition",
                requisition.getId().toString(), null, AuditDetails.of("number", requisition.getNumber()));
        return requisition;
    }

    private void submit(Requisition requisition, Demander demander, RequisitionInput clean, List<PricedLine> lines,
                        Instant now) {
        DemanderDetails details = demander.details();
        Set<UUID> authorised = demanderProductRepository.findByDemanderId(demander.getId()).stream()
                .map(DemanderProduct::getProductId).collect(Collectors.toSet());
        Instant lastOnSchedule = requisitionRepository.lastOnScheduleSubmission(demander.getId());
        RequisitionSchedule.Check schedule = RequisitionSchedule.check(details.requisitionFrequency(),
                details.requisitionDay(), today(),
                lastOnSchedule == null ? null : LocalDate.ofInstant(lastOnSchedule, clock.getZone()));
        BigDecimal value = lines.stream().map(l -> l.unitCost().multiply(BigDecimal.valueOf(l.quantity())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        String offScheduleReason = RequisitionPolicy.check(demander.getName(), details, authorised, schedule,
                new RequisitionPolicy.Submission(clean.priority(), clean.offScheduleReason(), value,
                        productNames(lines)));
        requisition.submit(header(clean, offScheduleReason), placement(demander), lines, now);
    }

    private void afterSave(Requisition requisition, Demander demander, Person actor, boolean submitted,
                           String draftAction) {
        String action = submitted ? "REQUISITION_SUBMITTED" : draftAction;
        auditLogService.append(actor.id(), requisition.getFacilityId(), action, "Requisition",
                requisition.getId().toString(), null, AuditDetails.of("number", requisition.getNumber(),
                        "demander", demander.getName(), "priority", requisition.getPriority().label(),
                        "items", requisition.getLines().size(), "value", Rands.format(requisition.value())));
        if (submitted) {
            history.record(requisition.getId(), RequisitionEvent.Kind.SUBMITTED, actor.name(),
                    requisition.getOffScheduleReason() == null ? null
                            : "Off schedule: " + requisition.getOffScheduleReason());
            notifier.submitted(requisition, RequisitionNotifier.Ward.of(demander));
        }
    }

    // Products must exist and be active; each line is valued at the
    // catalogue's current unit cost.
    private List<PricedLine> price(List<RequisitionInput.LineInput> lines) {
        Map<UUID, PharmacyProduct> products = products(lines.stream().map(RequisitionInput.LineInput::productId)
                .toList());
        Map<UUID, BigDecimal> costs = unitCosts.forProducts(products.keySet());
        return lines.stream().map(line -> {
            PharmacyProduct product = products.get(line.productId());
            if (product == null) {
                throw new PharmacyValidationException("A product on the requisition no longer exists.");
            }
            if (!product.isActive()) {
                throw new PharmacyValidationException(product.getDisplayName() + " is archived and can't be requested.");
            }
            return new PricedLine(line.productId(), line.quantity(), costs.getOrDefault(line.productId(),
                    BigDecimal.ZERO), line.reason());
        }).toList();
    }

    private Map<UUID, PharmacyProduct> products(List<UUID> ids) {
        return productRepository.findAllById(ids).stream()
                .collect(Collectors.toMap(PharmacyProduct::getId, Function.identity()));
    }

    private Map<UUID, String> productNames(List<PricedLine> lines) {
        Map<UUID, PharmacyProduct> products = products(lines.stream().map(PricedLine::productId).toList());
        Map<UUID, String> names = new LinkedHashMap<>();
        lines.forEach(line -> names.put(line.productId(), products.get(line.productId()).getDisplayName()));
        return names;
    }

    private Demander activeDemander(UUID demanderId) {
        Demander demander = demanderService.get(demanderId);
        if (!demander.isActive()) {
            throw new PharmacyValidationException(demander.getName() + " is switched off and can't send requisitions.");
        }
        return demander;
    }

    private void requireRequesterOrManager(Requisition requisition, Person actor) {
        boolean requester = requisition.getRequestedBy().equals(actor.id());
        if (!requester && !permissionService.hasAccess(ModuleCode.PHRM, PermissionLevel.MANAGE)) {
            throw new InvalidRequisitionException("Only the person who raised this requisition, or the pharmacy,"
                    + " can change it.");
        }
    }

    private static Placement placement(Demander demander) {
        DemanderDetails details = demander.details();
        return new Placement(details.storeLocationId(), details.costCentreId());
    }

    private static Header header(RequisitionInput input, String offScheduleReason) {
        return new Header(input.priority(), input.requiredBy(), offScheduleReason);
    }

    // A draft as the requester sees it, to tell whether a save changes anything.
    private static String snapshot(Requisition requisition) {
        return snapshot(requisition.getPriority(), requisition.getRequiredBy(), requisition.getOffScheduleReason(),
                requisition.getLines().stream().map(l -> l.getProductId() + ":" + l.getRequestedQuantity() + ":"
                        + Objects.toString(l.getReason(), "")).toList());
    }

    private static String snapshot(RequisitionInput input) {
        return snapshot(input.priority(), input.requiredBy(), input.offScheduleReason(), input.lines().stream()
                .map(l -> l.productId() + ":" + l.quantity() + ":" + Objects.toString(l.reason(), "")).toList());
    }

    private static String snapshot(RequisitionPriority priority, LocalDate requiredBy, String offScheduleReason,
                                   List<String> lines) {
        return priority + "|" + requiredBy + "|" + Objects.toString(offScheduleReason, "") + "|"
                + String.join(",", lines);
    }

    private LocalDate today() {
        return LocalDate.now(clock);
    }
}
