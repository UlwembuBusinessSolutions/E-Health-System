package co.ehealth.platform.pharmacy.requisition;

import co.ehealth.platform.pharmacy.count.StockCountLock;
import co.ehealth.platform.pharmacy.demander.DemanderService;
import co.ehealth.platform.pharmacy.stock.PharmacyProduct;
import co.ehealth.platform.pharmacy.stock.PharmacyProductRepository;
import co.ehealth.platform.pharmacy.stock.PharmacyStockLocation;
import co.ehealth.platform.pharmacy.stock.PharmacyStockLocationRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

// The Issue screen's starting point: for every line still owed, the store's
// usable batches earliest-expiry first and a proposed pick (IssueAllocator).
// Batches expiring within SHORT_DATED_DAYS are flagged so the pharmacist can
// check the ward will use them in time.
@Component
public class RequisitionIssuePlanner {

    static final int SHORT_DATED_DAYS = 30;

    private final RequisitionService requisitionService;
    private final DemanderService demanderService;
    private final PharmacyProductRepository productRepository;
    private final PharmacyStockLocationRepository locationRepository;
    private final RequisitionStock stock;
    private final StockCountLock countLock;
    private final Clock clock;

    public RequisitionIssuePlanner(RequisitionService requisitionService, DemanderService demanderService,
                                   PharmacyProductRepository productRepository,
                                   PharmacyStockLocationRepository locationRepository, RequisitionStock stock,
                                   StockCountLock countLock, Clock clock) {
        this.requisitionService = requisitionService;
        this.demanderService = demanderService;
        this.productRepository = productRepository;
        this.locationRepository = locationRepository;
        this.stock = stock;
        this.countLock = countLock;
        this.clock = clock;
    }

    public record IssuePlan(UUID requisitionId, String number, RequisitionStatus status, RequisitionPriority priority,
                            String demanderName, String storeName, boolean storeCounting, long version,
                            List<PlanLine> lines) {
    }

    public record PlanLine(UUID lineId, UUID productId, String code, String name, String unit, boolean coldChain,
                           int approved, int issued, int outstanding, long inStore, List<PlanLot> lots,
                           List<IssueAllocator.Allocation> proposal) {
    }

    public record PlanLot(UUID batchId, String lotNumber, LocalDate expiryDate, long available, Long daysToExpiry,
                          boolean shortDated) {
    }

    @Transactional(readOnly = true)
    public IssuePlan plan(UUID requisitionId) {
        Requisition r = requisitionService.get(requisitionId);
        LocalDate today = LocalDate.now(clock);
        List<RequisitionLine> owed = r.getLines().stream().filter(line -> line.outstanding() > 0).toList();
        List<UUID> productIds = owed.stream().map(RequisitionLine::getProductId).toList();
        Map<UUID, PharmacyProduct> products = productRepository.findAllById(productIds).stream()
                .collect(Collectors.toMap(PharmacyProduct::getId, Function.identity()));
        Map<UUID, List<IssueAllocator.Lot>> lots = stock.lots(r.getStoreLocationId(), productIds);

        List<PlanLine> lines = owed.stream().map(line -> {
            PharmacyProduct product = products.get(line.getProductId());
            List<IssueAllocator.Lot> usable = IssueAllocator.usable(lots.getOrDefault(line.getProductId(), List.of()),
                    today);
            return new PlanLine(line.getId(), line.getProductId(), product.getCode(), product.getDisplayName(),
                    product.getBaseUnit().name(), product.isColdChain(), line.getApprovedQuantity(),
                    line.getIssuedQuantity(), line.outstanding(),
                    usable.stream().mapToLong(IssueAllocator.Lot::available).sum(),
                    usable.stream().map(lot -> planLot(lot, today)).toList(),
                    IssueAllocator.allocate(line.outstanding(), usable, today));
        }).toList();

        String storeName = locationRepository.findById(r.getStoreLocationId()).map(PharmacyStockLocation::getName)
                .orElse(null);
        return new IssuePlan(r.getId(), r.getNumber(), r.getStatus(), r.getPriority(),
                demanderService.get(r.getDemanderId()).getName(), storeName,
                countLock.isCounting(r.getStoreLocationId()), r.getVersion(), lines);
    }

    private static PlanLot planLot(IssueAllocator.Lot lot, LocalDate today) {
        Long days = lot.expiryDate() == null ? null : ChronoUnit.DAYS.between(today, lot.expiryDate());
        return new PlanLot(lot.batchId(), lot.lotNumber(), lot.expiryDate(), lot.available(), days,
                days != null && days <= SHORT_DATED_DAYS);
    }
}
