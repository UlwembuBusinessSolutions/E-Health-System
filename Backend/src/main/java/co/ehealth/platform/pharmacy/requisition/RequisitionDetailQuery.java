package co.ehealth.platform.pharmacy.requisition;

import co.ehealth.platform.pharmacy.count.StockCountLock;
import co.ehealth.platform.pharmacy.demander.CostCentreRepository;
import co.ehealth.platform.pharmacy.demander.Demander;
import co.ehealth.platform.pharmacy.demander.DemanderDetails;
import co.ehealth.platform.pharmacy.demander.DemanderEnums;
import co.ehealth.platform.pharmacy.demander.DemanderProduct;
import co.ehealth.platform.pharmacy.demander.DemanderProductRepository;
import co.ehealth.platform.pharmacy.demander.DemanderQuery;
import co.ehealth.platform.pharmacy.demander.DemanderService;
import co.ehealth.platform.pharmacy.stock.PharmacyBatch;
import co.ehealth.platform.pharmacy.stock.PharmacyBatchRepository;
import co.ehealth.platform.pharmacy.stock.PharmacyProduct;
import co.ehealth.platform.pharmacy.stock.PharmacyProductRepository;
import co.ehealth.platform.pharmacy.stock.PharmacyStockLocation;
import co.ehealth.platform.pharmacy.stock.PharmacyStockLocationRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

// One requisition as its pages show it: the demander and its rules, the cost
// centre's budget, each line with the ward's and the store's stock, the issue
// notes by batch, the history, and what the person viewing may do with it.
@Component
public class RequisitionDetailQuery {

    private final RequisitionService requisitionService;
    private final RequisitionIssueRepository issueRepository;
    private final RequisitionEventRepository eventRepository;
    private final RequisitionApprovalService approvalService;
    private final DemanderService demanderService;
    private final DemanderQuery demanderQuery;
    private final DemanderProductRepository demanderProductRepository;
    private final CostCentreRepository costCentreRepository;
    private final CostCentreUsage costCentreUsage;
    private final PharmacyProductRepository productRepository;
    private final PharmacyBatchRepository batchRepository;
    private final PharmacyStockLocationRepository locationRepository;
    private final RequisitionStock stock;
    private final StockCountLock countLock;
    private final Clock clock;

    public RequisitionDetailQuery(RequisitionService requisitionService, RequisitionIssueRepository issueRepository,
                                  RequisitionEventRepository eventRepository, RequisitionApprovalService approvalService,
                                  DemanderService demanderService, DemanderQuery demanderQuery,
                                  DemanderProductRepository demanderProductRepository,
                                  CostCentreRepository costCentreRepository, CostCentreUsage costCentreUsage,
                                  PharmacyProductRepository productRepository, PharmacyBatchRepository batchRepository,
                                  PharmacyStockLocationRepository locationRepository, RequisitionStock stock,
                                  StockCountLock countLock, Clock clock) {
        this.requisitionService = requisitionService;
        this.issueRepository = issueRepository;
        this.eventRepository = eventRepository;
        this.approvalService = approvalService;
        this.demanderService = demanderService;
        this.demanderQuery = demanderQuery;
        this.demanderProductRepository = demanderProductRepository;
        this.costCentreRepository = costCentreRepository;
        this.costCentreUsage = costCentreUsage;
        this.productRepository = productRepository;
        this.batchRepository = batchRepository;
        this.locationRepository = locationRepository;
        this.stock = stock;
        this.countLock = countLock;
        this.clock = clock;
    }

    public record Detail(UUID id, String number, RequisitionStatus status, RequisitionPriority priority,
                         LocalDate requiredBy, String offScheduleReason, UUID requestedById, String requestedByName,
                         Instant createdAt, Instant submittedAt, String decidedByName, Instant decidedAt,
                         String declineReason, String closedByName, Instant closedAt, String closeReason,
                         long version, BigDecimal value, BigDecimal requestedValue, String clinicName,
                         UUID storeLocationId, String storeName, DemanderInfo demander, CostCentreInfo costCentre,
                         List<LineView> lines, List<IssueView> issues, List<EventView> history, Actions actions) {
    }

    public record DemanderInfo(UUID id, String code, String name, DemanderEnums.UnitType unitType, String headName,
                               boolean restrictItems, boolean allowUrgent, boolean requireAuthorisation,
                               DemanderEnums.RequisitionFrequency frequency, DemanderEnums.RequisitionDay day,
                               BigDecimal maxValue) {
    }

    public record CostCentreInfo(UUID id, String accountNumber, String name, BigDecimal annualBudget, BigDecimal used,
                                 BigDecimal remaining) {
    }

    public record LineView(UUID id, int lineNo, UUID productId, String code, String name, String unit, int requested,
                           Integer approved, int issued, int closed, int outstanding, BigDecimal unitCost, BigDecimal value,
                           String reason, String approverNote, long wardHas, long inStore, Integer min, Integer max,
                           boolean coldChain) {
    }

    public record IssueView(UUID id, String number, Instant issuedAt, String issuedByName, String collectedBy,
                            BigDecimal value, List<IssuedBatch> batches) {
    }

    public record IssuedBatch(UUID lineId, String product, String lotNumber, LocalDate expiryDate, int quantity) {
    }

    public record EventView(Instant at, RequisitionEvent.Kind kind, String actorName, String detail) {
    }

    /** What the viewer may do now; decideBlockedReason explains a refused approval. */
    public record Actions(boolean canEdit, boolean canCancel, boolean canDecide, String decideBlockedReason,
                          boolean canIssue, boolean canClose, boolean storeCounting) {
    }

    @Transactional(readOnly = true)
    public Detail detail(UUID id, UUID viewerId, boolean viewerManagesPharmacy) {
        Requisition r = requisitionService.get(id);
        if (r.getStatus() == RequisitionStatus.DRAFT && !r.getRequestedBy().equals(viewerId) && !viewerManagesPharmacy) {
            throw new RequisitionNotFoundException();
        }
        Demander demander = demanderService.get(r.getDemanderId());
        DemanderDetails d = demander.details();
        DemanderQuery.Names names = demanderQuery.names(d);
        List<UUID> productIds = r.getLines().stream().map(RequisitionLine::getProductId).toList();
        Map<UUID, PharmacyProduct> products = productRepository.findAllById(productIds).stream()
                .collect(Collectors.toMap(PharmacyProduct::getId, Function.identity()));
        Map<UUID, DemanderProduct> levels = demanderProductRepository.findByDemanderId(demander.getId()).stream()
                .collect(Collectors.toMap(DemanderProduct::getProductId, Function.identity()));
        UUID wardLocation = locationRepository.findByDemanderId(demander.getId()).map(PharmacyStockLocation::getId)
                .orElse(null);
        Map<UUID, Long> wardHas = stock.onHand(wardLocation, productIds);
        Map<UUID, Long> inStore = stock.usable(r.getStoreLocationId(), productIds, LocalDate.now(clock));

        List<LineView> lines = r.getLines().stream().map(line -> {
            PharmacyProduct product = products.get(line.getProductId());
            DemanderProduct level = levels.get(line.getProductId());
            return new LineView(line.getId(), line.getLineNo(), line.getProductId(), product.getCode(),
                    product.getDisplayName(), product.getBaseUnit().name(), line.getRequestedQuantity(),
                    line.getApprovedQuantity(), line.getIssuedQuantity(), line.getClosedQuantity(), line.outstanding(),
                    line.getUnitCost(),
                    line.value(), line.getReason(), line.getApproverNote(),
                    wardHas.getOrDefault(line.getProductId(), 0L), inStore.getOrDefault(line.getProductId(), 0L),
                    level == null ? null : level.getMinQuantity(), level == null ? null : level.getMaxQuantity(),
                    product.isColdChain());
        }).toList();

        boolean storeCounting = countLock.isCounting(r.getStoreLocationId());
        boolean requester = r.getRequestedBy().equals(viewerId);
        RequisitionApprovalService.DecisionRight right = approvalService.decisionRight(r, demander, viewerId);
        boolean submitted = r.getStatus() == RequisitionStatus.SUBMITTED;
        Actions actions = new Actions(
                r.getStatus() == RequisitionStatus.DRAFT && (requester || viewerManagesPharmacy),
                (r.getStatus() == RequisitionStatus.DRAFT || submitted) && (requester || viewerManagesPharmacy),
                submitted && viewerManagesPharmacy && right.allowed(),
                submitted && viewerManagesPharmacy ? right.reason() : null,
                r.getStatus().awaitsIssue() && viewerManagesPharmacy && !storeCounting,
                r.getStatus().awaitsIssue() && viewerManagesPharmacy,
                storeCounting);

        return new Detail(r.getId(), r.getNumber(), r.getStatus(), r.getPriority(), r.getRequiredBy(),
                r.getOffScheduleReason(), r.getRequestedBy(), r.getRequestedByName(), r.getCreatedAt(),
                r.getSubmittedAt(), r.getDecidedByName(), r.getDecidedAt(), r.getDeclineReason(), r.getClosedByName(),
                r.getClosedAt(), r.getCloseReason(), r.getVersion(), r.value(), r.requestedValue(), names.clinic(),
                r.getStoreLocationId(), storeName(r.getStoreLocationId()),
                new DemanderInfo(demander.getId(), demander.getCode(), demander.getName(), d.unitType(),
                        names.headName(), d.restrictItems(), d.allowUrgent(), d.requireAuthorisation(),
                        d.requisitionFrequency(), d.requisitionDay(), d.maxRequisitionValue()),
                costCentre(r.getCostCentreId()), lines, issues(r, products), history(r), actions);
    }

    CostCentreInfo costCentre(UUID costCentreId) {
        if (costCentreId == null) {
            return null;
        }
        return costCentreRepository.findById(costCentreId).map(cc -> {
            CostCentreUsage.Usage usage = costCentreUsage.forCostCentres(List.of(cc.getId())).get(cc.getId());
            return new CostCentreInfo(cc.getId(), cc.details().accountNumber(), cc.details().name(),
                    cc.details().annualBudget(), usage.used(), usage.remaining());
        }).orElse(null);
    }

    private List<IssueView> issues(Requisition r, Map<UUID, PharmacyProduct> products) {
        List<RequisitionIssue> issues = issueRepository.findByRequisitionIdOrderByIssuedAtAsc(r.getId());
        Map<UUID, PharmacyBatch> batches = batchRepository.findAllById(issues.stream()
                        .flatMap(i -> i.getLines().stream().map(RequisitionIssueLine::getBatchId)).distinct().toList())
                .stream().collect(Collectors.toMap(PharmacyBatch::getId, Function.identity()));
        return issues.stream().map(issue -> new IssueView(issue.getId(), issue.getNumber(), issue.getIssuedAt(),
                issue.getIssuedByName(), issue.getCollectedBy(), issue.getValue(), issue.getLines().stream()
                .map(line -> {
                    PharmacyBatch batch = batches.get(line.getBatchId());
                    PharmacyProduct product = products.get(line.getProductId());
                    return new IssuedBatch(line.getRequisitionLineId(),
                            product == null ? "" : product.getDisplayName(),
                            batch == null ? "" : batch.getLotNumber(), batch == null ? null : batch.getExpiryDate(),
                            line.getQuantity());
                }).toList())).toList();
    }

    private List<EventView> history(Requisition r) {
        return eventRepository.findByRequisitionIdOrderByOccurredAtAsc(r.getId()).stream()
                .map(e -> new EventView(e.getOccurredAt(), e.getKind(), e.getActorName(), e.getDetail())).toList();
    }

    private String storeName(UUID locationId) {
        return locationRepository.findById(locationId).map(PharmacyStockLocation::getName).orElse(null);
    }
}
