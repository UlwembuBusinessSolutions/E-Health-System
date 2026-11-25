package co.ehealth.platform.pharmacy.requisition;

import co.ehealth.platform.core.audit.AuditDetails;
import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.pharmacy.Rands;
import co.ehealth.platform.pharmacy.count.StockCountLock;
import co.ehealth.platform.pharmacy.demander.Demander;
import co.ehealth.platform.pharmacy.demander.DemanderService;
import co.ehealth.platform.pharmacy.requisition.Requisition.Person;
import co.ehealth.platform.pharmacy.stock.PharmacyProduct;
import co.ehealth.platform.pharmacy.stock.PharmacyProductRepository;
import co.ehealth.platform.pharmacy.stock.PharmacyStockLedgerService;
import co.ehealth.platform.pharmacy.stock.PharmacyStockLedgerService.EntryRequest;
import co.ehealth.platform.pharmacy.stock.PharmacyStockLocation;
import co.ehealth.platform.pharmacy.stock.PharmacyStockLocationRepository;
import co.ehealth.platform.pharmacy.stock.PharmacyStockLocationService;
import co.ehealth.platform.pharmacy.stock.PharmacyStockTransaction;
import co.ehealth.platform.pharmacy.stock.PharmacyValidationException;
import co.ehealth.platform.pharmacy.stock.StaleRecordException;
import co.ehealth.platform.pharmacy.stock.StockBucket;
import co.ehealth.platform.pharmacy.stock.StockJson;
import co.ehealth.platform.pharmacy.stock.StockTransactionType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

// Issues an approved requisition from its store, by batch (Tshwane's Create
// Issue). One issue note moves the stock in two ledger postings: out of the
// store (TRANSFER_DISPATCH) and into the demander's own location
// (TRANSFER_RECEIPT). Unlike Tshwane, nothing more than is still owed can go,
// no batch can give more than it holds, expired batches can't be used, and a
// short issue leaves the requisition PART_ISSUED unless the rest is closed on
// purpose with a reason.
@Service
public class RequisitionIssueService {

    private final RequisitionRepository requisitionRepository;
    private final RequisitionIssueRepository issueRepository;
    private final DemanderService demanderService;
    private final PharmacyStockLocationService locationService;
    private final PharmacyStockLocationRepository locationRepository;
    private final RequisitionStock stock;
    private final PharmacyStockLedgerService ledger;
    private final StockCountLock countLock;
    private final PharmacyProductRepository productRepository;
    private final StockJson stockJson;
    private final RequisitionHistory history;
    private final RequisitionNotifier notifier;
    private final AuditLogService auditLogService;
    private final Clock clock;

    public RequisitionIssueService(RequisitionRepository requisitionRepository, RequisitionIssueRepository issueRepository,
                                   DemanderService demanderService, PharmacyStockLocationService locationService,
                                   PharmacyStockLocationRepository locationRepository, RequisitionStock stock,
                                   PharmacyStockLedgerService ledger, StockCountLock countLock,
                                   PharmacyProductRepository productRepository, StockJson stockJson,
                                   RequisitionHistory history, RequisitionNotifier notifier,
                                   AuditLogService auditLogService, Clock clock) {
        this.requisitionRepository = requisitionRepository;
        this.issueRepository = issueRepository;
        this.demanderService = demanderService;
        this.locationService = locationService;
        this.locationRepository = locationRepository;
        this.stock = stock;
        this.ledger = ledger;
        this.countLock = countLock;
        this.productRepository = productRepository;
        this.stockJson = stockJson;
        this.history = history;
        this.notifier = notifier;
        this.auditLogService = auditLogService;
        this.clock = clock;
    }

    public record BatchPick(UUID batchId, Integer quantity) {
    }

    public record LineIssue(UUID lineId, List<BatchPick> batches) {
    }

    public record IssueCommand(List<LineIssue> lines, String collectedBy, boolean closeRest, String closeReason,
                               String idempotencyKey) {
    }

    public record IssueResult(Requisition requisition, RequisitionIssue issue) {
    }

    @Transactional
    public IssueResult issue(UUID requisitionId, IssueCommand command, Person actor) {
        String key = RequisitionInput.text(command.idempotencyKey(), 100, "The request key");
        if (key == null) {
            throw new PharmacyValidationException("The issue request needs a key so a double click can't issue twice.");
        }
        String closeReason = command.closeRest() ? requiredReason(command.closeReason()) : null;
        Requisition requisition = requisitionRepository.findByIdForUpdate(requisitionId)
                .orElseThrow(RequisitionNotFoundException::new);
        // Checked under the lock, so a double click that arrived at the same
        // moment sees the first click's issue note instead of issuing again.
        Optional<RequisitionIssue> replay = issueRepository.findByIdempotencyKey(key);
        if (replay.isPresent()) {
            return new IssueResult(requisition, replay.get());
        }
        if (!requisition.getStatus().awaitsIssue()) {
            throw new InvalidRequisitionException("This requisition is not waiting to be issued.");
        }
        countLock.ensureNotCounting(requisition.getStoreLocationId());

        Map<UUID, List<BatchPick>> picks = picksByLine(requisition, command.lines());
        if (picks.isEmpty()) {
            throw new PharmacyValidationException("Choose something to issue, or close what is still owed.");
        }
        checkBatches(requisition, picks);

        Demander demander = demanderService.get(requisition.getDemanderId());
        PharmacyStockLocation demanderLocation = locationService.getOrCreateDemanderLocation(
                requisition.getFacilityId(), demander.getId(), demander.getCode(), demander.getName());
        Instant now = clock.instant();
        String number = String.format("ISS-%06d", requisitionRepository.nextIssueNumberValue());
        List<RequisitionIssueLine> issueLines = issueLines(requisition, picks);
        RequisitionIssue issue = issueRepository.save(new RequisitionIssue(number, requisition.getId(),
                requisition.getStoreLocationId(), demanderLocation.getId(), actor, now,
                RequisitionInput.text(command.collectedBy(), 200, "Collected by"),
                post(StockTransactionType.TRANSFER_DISPATCH, requisition, demander, issueLines,
                        requisition.getStoreLocationId(), -1, number, key + ":out", command, actor).getId(),
                post(StockTransactionType.TRANSFER_RECEIPT, requisition, demander, issueLines,
                        demanderLocation.getId(), 1, number, key + ":in", command, actor).getId(),
                key, issueLines));

        requisition.recordIssue(issuedByLine(issueLines), now);
        Map<UUID, Integer> closedByLine = command.closeRest() && requisition.hasOutstanding()
                ? outstandingByLine(requisition) : Map.of();
        if (!closedByLine.isEmpty()) {
            requisition.closeRemaining(closeReason, actor, now);
        }
        requisitionRepository.save(requisition);

        Map<UUID, String> names = productNames(requisition);
        history.record(requisition.getId(), RequisitionEvent.Kind.ISSUED, actor.name(), number + " · "
                + lines(picks.size()) + " · " + Rands.format(issue.getValue()));
        auditLogService.append(actor.id(), requisition.getFacilityId(), "REQUISITION_ISSUED", "Requisition",
                requisition.getId().toString(), null, AuditDetails.of("number", requisition.getNumber(),
                        "issueNumber", number, "demander", demander.getName(), "lines", picks.size(),
                        "value", Rands.format(issue.getValue())));
        notifier.issued(requisition, RequisitionNotifier.Ward.of(demander), issue, storeName(requisition), names);
        if (!closedByLine.isEmpty()) {
            recordClosed(requisition, demander, closedByLine, names, actor);
        }
        return new IssueResult(requisition, issue);
    }

    /** Nothing more will be issued: what is still owed is closed with a reason. */
    @Transactional
    public Requisition closeRemaining(UUID requisitionId, String reason, Long expectedVersion, Person actor) {
        String cleanReason = requiredReason(reason);
        Requisition requisition = requisitionRepository.findByIdForUpdate(requisitionId)
                .orElseThrow(RequisitionNotFoundException::new);
        StaleRecordException.check(expectedVersion, requisition.getVersion(), "requisition");
        Map<UUID, Integer> closedByLine = outstandingByLine(requisition);
        requisition.closeRemaining(cleanReason, actor, clock.instant());
        requisitionRepository.save(requisition);
        recordClosed(requisition, demanderService.get(requisition.getDemanderId()), closedByLine,
                productNames(requisition), actor);
        return requisition;
    }

    private void recordClosed(Requisition requisition, Demander demander, Map<UUID, Integer> closedByLine,
                              Map<UUID, String> names, Person actor) {
        history.record(requisition.getId(), RequisitionEvent.Kind.CLOSED, actor.name(), requisition.getCloseReason());
        auditLogService.append(actor.id(), requisition.getFacilityId(), "REQUISITION_CLOSED", "Requisition",
                requisition.getId().toString(), null, AuditDetails.of("number", requisition.getNumber(),
                        "demander", demander.getName(), "linesClosed", closedByLine.size()));
        notifier.closed(requisition, RequisitionNotifier.Ward.of(demander), closedByLine, names);
    }

    // Requested batches per line; lines and picks with nothing to issue are dropped.
    private Map<UUID, List<BatchPick>> picksByLine(Requisition requisition, List<LineIssue> lines) {
        Map<UUID, List<BatchPick>> picks = new LinkedHashMap<>();
        for (LineIssue line : lines == null ? List.<LineIssue>of() : lines) {
            if (line == null || line.lineId() == null) {
                throw new PharmacyValidationException("Every issued line must say which requisition line it is.");
            }
            requisition.line(line.lineId());
            List<BatchPick> batches = (line.batches() == null ? List.<BatchPick>of() : line.batches()).stream()
                    .filter(pick -> pick != null && pick.quantity() != null && pick.quantity() != 0).toList();
            for (BatchPick pick : batches) {
                if (pick.batchId() == null || pick.quantity() < 0) {
                    throw new PharmacyValidationException("Every batch needs a batch and a quantity above 0.");
                }
            }
            if (!batches.isEmpty()) {
                if (picks.put(line.lineId(), batches) != null) {
                    throw new PharmacyValidationException("A requisition line can only appear once in an issue.");
                }
            }
        }
        return picks;
    }

    // Each batch must be the line's product, in the store, not expired, and
    // hold what is taken from it; each line can't take more than is owed.
    private void checkBatches(Requisition requisition, Map<UUID, List<BatchPick>> picks) {
        LocalDate today = LocalDate.now(clock);
        Map<UUID, List<IssueAllocator.Lot>> lots = stock.lots(requisition.getStoreLocationId(),
                picks.keySet().stream().map(lineId -> requisition.line(lineId).getProductId()).toList());
        Map<UUID, PharmacyProduct> products = productRepository.findAllById(lots.keySet()).stream()
                .collect(Collectors.toMap(PharmacyProduct::getId, p -> p));
        picks.forEach((lineId, batches) -> {
            RequisitionLine line = requisition.line(lineId);
            int total = batches.stream().mapToInt(BatchPick::quantity).sum();
            if (total > line.outstanding()) {
                throw new InvalidRequisitionException("You can't issue more than is still owed on a line ("
                        + line.outstanding() + ").");
            }
            Map<UUID, IssueAllocator.Lot> usable = IssueAllocator.usable(lots.getOrDefault(line.getProductId(),
                    List.of()), today).stream().collect(Collectors.toMap(IssueAllocator.Lot::batchId, lot -> lot));
            Map<UUID, Integer> takenByBatch = batches.stream().collect(Collectors.groupingBy(BatchPick::batchId,
                    Collectors.summingInt(BatchPick::quantity)));
            takenByBatch.forEach((batchId, taken) -> {
                IssueAllocator.Lot lot = usable.get(batchId);
                String product = products.containsKey(line.getProductId())
                        ? products.get(line.getProductId()).getDisplayName() : "this product";
                if (lot == null) {
                    throw new PharmacyValidationException("A chosen batch of " + product
                            + " isn't in the store, or has expired.");
                }
                if (taken > lot.available()) {
                    throw new PharmacyValidationException("Batch " + lot.lotNumber() + " of " + product + " holds only "
                            + lot.available() + ".");
                }
            });
        });
    }

    private List<RequisitionIssueLine> issueLines(Requisition requisition, Map<UUID, List<BatchPick>> picks) {
        List<RequisitionIssueLine> lines = new ArrayList<>();
        picks.forEach((lineId, batches) -> {
            RequisitionLine line = requisition.line(lineId);
            batches.forEach(pick -> lines.add(new RequisitionIssueLine(lineId, line.getProductId(), pick.batchId(),
                    pick.quantity(), line.getUnitCost())));
        });
        return lines;
    }

    private PharmacyStockTransaction post(StockTransactionType type, Requisition requisition, Demander demander,
                                          List<RequisitionIssueLine> lines, UUID locationId, int sign,
                                          String issueNumber, String key, IssueCommand command, Person actor) {
        List<EntryRequest> entries = lines.stream().map(line -> new EntryRequest(line.getProductId(),
                line.getBatchId(), locationId, StockBucket.AVAILABLE, (long) sign * line.getQuantity())).toList();
        return ledger.postEntries(type, requisition.getFacilityId(), actor.id(), actor.name(),
                "Issued to " + demander.getName() + " (" + requisition.getNumber() + ")", issueNumber,
                "requisition-issue:" + key, stockJson.hash(command), entries);
    }

    private static Map<UUID, Integer> issuedByLine(List<RequisitionIssueLine> lines) {
        return lines.stream().collect(Collectors.groupingBy(RequisitionIssueLine::getRequisitionLineId,
                LinkedHashMap::new, Collectors.summingInt(RequisitionIssueLine::getQuantity)));
    }

    private static Map<UUID, Integer> outstandingByLine(Requisition requisition) {
        Map<UUID, Integer> outstanding = new HashMap<>();
        requisition.getLines().stream().filter(line -> line.outstanding() > 0)
                .forEach(line -> outstanding.put(line.getId(), line.outstanding()));
        return outstanding;
    }

    private static String lines(int count) {
        return count == 1 ? "1 line" : count + " lines";
    }

    private static String requiredReason(String reason) {
        String clean = RequisitionInput.text(reason, 500, "The reason");
        if (clean == null) {
            throw new PharmacyValidationException("Please give a reason for closing what is still owed.");
        }
        return clean;
    }

    private String storeName(Requisition requisition) {
        return locationRepository.findById(requisition.getStoreLocationId()).map(PharmacyStockLocation::getName)
                .orElse("the store");
    }

    private Map<UUID, String> productNames(Requisition requisition) {
        return productRepository.findAllById(requisition.getLines().stream().map(RequisitionLine::getProductId).toList())
                .stream().collect(Collectors.toMap(PharmacyProduct::getId, PharmacyProduct::getDisplayName));
    }
}
