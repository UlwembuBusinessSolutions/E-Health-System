package co.ehealth.platform.pharmacy.requisition;

import co.ehealth.platform.pharmacy.catalogue.ProductUnitCosts;
import co.ehealth.platform.pharmacy.demander.Demander;
import co.ehealth.platform.pharmacy.demander.DemanderDetails;
import co.ehealth.platform.pharmacy.demander.DemanderProduct;
import co.ehealth.platform.pharmacy.demander.DemanderProductRepository;
import co.ehealth.platform.pharmacy.demander.DemanderQuery;
import co.ehealth.platform.pharmacy.demander.DemanderService;
import co.ehealth.platform.pharmacy.stock.PharmacyProduct;
import co.ehealth.platform.pharmacy.stock.PharmacyProductRepository;
import co.ehealth.platform.pharmacy.stock.PharmacyStockLocation;
import co.ehealth.platform.pharmacy.stock.PharmacyStockLocationRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

// What the New requisition form shows once a demander is chosen: its rules,
// whether today is its requisition day, the cost centre's budget, and its
// authorised items with what the ward holds and a suggested quantity
// (max − what the ward holds, never below 0, as on Tshwane). Also the product
// search behind "Add an item".
@Component
public class RequisitionFormQuery {

    private static final int SEARCH_LIMIT = 25;

    private final DemanderService demanderService;
    private final DemanderQuery demanderQuery;
    private final DemanderProductRepository demanderProductRepository;
    private final PharmacyProductRepository productRepository;
    private final PharmacyStockLocationRepository locationRepository;
    private final RequisitionRepository requisitionRepository;
    private final RequisitionDetailQuery detailQuery;
    private final RequisitionStock stock;
    private final ProductUnitCosts unitCosts;
    private final Clock clock;

    public RequisitionFormQuery(DemanderService demanderService, DemanderQuery demanderQuery,
                                DemanderProductRepository demanderProductRepository,
                                PharmacyProductRepository productRepository,
                                PharmacyStockLocationRepository locationRepository,
                                RequisitionRepository requisitionRepository, RequisitionDetailQuery detailQuery,
                                RequisitionStock stock, ProductUnitCosts unitCosts, Clock clock) {
        this.demanderService = demanderService;
        this.demanderQuery = demanderQuery;
        this.demanderProductRepository = demanderProductRepository;
        this.productRepository = productRepository;
        this.locationRepository = locationRepository;
        this.requisitionRepository = requisitionRepository;
        this.detailQuery = detailQuery;
        this.stock = stock;
        this.unitCosts = unitCosts;
        this.clock = clock;
    }

    public record FormOptions(RequisitionDetailQuery.DemanderInfo demander, String clinicName, String storeName,
                              RequisitionDetailQuery.CostCentreInfo costCentre, RequisitionSchedule.Check schedule,
                              List<FormProduct> authorisedItems) {
    }

    public record FormProduct(UUID productId, String code, String name, String unit, long wardHas, Integer min,
                              Integer max, Integer suggested, BigDecimal unitCost, boolean authorised) {
    }

    @Transactional(readOnly = true)
    public FormOptions options(UUID demanderId) {
        Demander demander = demanderService.get(demanderId);
        DemanderDetails d = demander.details();
        DemanderQuery.Names names = demanderQuery.names(d);
        Instant last = requisitionRepository.lastOnScheduleSubmission(demanderId);
        RequisitionSchedule.Check schedule = RequisitionSchedule.check(d.requisitionFrequency(), d.requisitionDay(),
                LocalDate.now(clock), last == null ? null : LocalDate.ofInstant(last, clock.getZone()));
        List<DemanderProduct> authorised = demanderProductRepository.findByDemanderId(demanderId);
        List<FormProduct> items = formProducts(demander, authorised.stream().map(DemanderProduct::getProductId)
                .toList(), authorised).stream().filter(item -> item.name() != null)
                .sorted(Comparator.comparing(FormProduct::name, String.CASE_INSENSITIVE_ORDER)).toList();
        return new FormOptions(new RequisitionDetailQuery.DemanderInfo(demander.getId(), demander.getCode(),
                demander.getName(), d.unitType(), names.headName(), d.restrictItems(), d.allowUrgent(),
                d.requireAuthorisation(), d.requisitionFrequency(), d.requisitionDay(), d.maxRequisitionValue()),
                names.clinic(), names.store(), detailQuery.costCentre(d.costCentreId()), schedule, items);
    }

    /** Products the demander may ask for: only its authorised items when it is restricted to them. */
    @Transactional(readOnly = true)
    public List<FormProduct> search(UUID demanderId, String q) {
        Demander demander = demanderService.get(demanderId);
        List<DemanderProduct> authorised = demanderProductRepository.findByDemanderId(demanderId);
        String needle = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);
        if (demander.details().restrictItems()) {
            return formProducts(demander, authorised.stream().map(DemanderProduct::getProductId).toList(), authorised)
                    .stream().filter(item -> item.name() != null && (needle.isEmpty()
                            || item.name().toLowerCase(Locale.ROOT).contains(needle)
                            || item.code().toLowerCase(Locale.ROOT).contains(needle)))
                    .sorted(Comparator.comparing(FormProduct::name, String.CASE_INSENSITIVE_ORDER))
                    .limit(SEARCH_LIMIT).toList();
        }
        List<UUID> found = productRepository.search(needle, true, PageRequest.of(0, SEARCH_LIMIT)).stream()
                .map(PharmacyProduct::getId).toList();
        return formProducts(demander, found, authorised);
    }

    private List<FormProduct> formProducts(Demander demander, List<UUID> productIds, List<DemanderProduct> authorised) {
        Map<UUID, PharmacyProduct> products = productRepository.findAllById(productIds).stream()
                .filter(PharmacyProduct::isActive)
                .collect(Collectors.toMap(PharmacyProduct::getId, Function.identity()));
        Map<UUID, DemanderProduct> levels = authorised.stream()
                .collect(Collectors.toMap(DemanderProduct::getProductId, Function.identity()));
        UUID wardLocation = locationRepository.findByDemanderId(demander.getId()).map(PharmacyStockLocation::getId)
                .orElse(null);
        Map<UUID, Long> wardHas = stock.onHand(wardLocation, products.keySet());
        Map<UUID, BigDecimal> costs = unitCosts.forProducts(products.keySet());
        return productIds.stream().filter(products::containsKey).map(id -> {
            PharmacyProduct product = products.get(id);
            DemanderProduct level = levels.get(id);
            long has = wardHas.getOrDefault(id, 0L);
            Integer max = level == null ? null : level.getMaxQuantity();
            Integer suggested = max == null ? null : (int) Math.max(0, max - has);
            return new FormProduct(id, product.getCode(), product.getDisplayName(), product.getBaseUnit().name(),
                    has, level == null ? null : level.getMinQuantity(), max, suggested,
                    costs.getOrDefault(id, BigDecimal.ZERO), level != null);
        }).toList();
    }
}
