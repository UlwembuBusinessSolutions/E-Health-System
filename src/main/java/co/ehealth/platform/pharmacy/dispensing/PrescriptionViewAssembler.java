package co.ehealth.platform.pharmacy.dispensing;

import co.ehealth.platform.pharmacy.stock.DrugSchedule;
import co.ehealth.platform.pharmacy.stock.PharmacyProduct;
import co.ehealth.platform.pharmacy.stock.PharmacyProductRepository;
import co.ehealth.platform.identity.User;
import co.ehealth.platform.patient.Patient;
import co.ehealth.platform.pharmacy.DispensingRecord;
import co.ehealth.platform.pharmacy.Prescription;
import co.ehealth.platform.pharmacy.PrescriptionItem;
import co.ehealth.platform.pharmacy.PrescriptionItemRepository;
import co.ehealth.platform.pharmacy.PrescriptionOutOfStockRecord;
import co.ehealth.platform.pharmacy.PrescriptionPurchaseItem;
import co.ehealth.platform.pharmacy.PrescriptionPurchaseItemRepository;
import co.ehealth.platform.pharmacy.PrescriptionStatus;
import co.ehealth.platform.pharmacy.stock.PharmacyBatch;
import co.ehealth.platform.pharmacy.stock.PharmacyBatchRepository;
import co.ehealth.platform.pharmacy.dispensing.PrescriptionItemResponse.LotView;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

// Builds the prescription views the pharmacy screens read — queue, search
// result detail, patient medication tab — for a whole list at once, so the
// number of database queries does not grow with the number of prescriptions.
@Component
public class PrescriptionViewAssembler {

    private final PrescriptionItemRepository itemRepository;
    private final ItemFactsLoader factsLoader;
    private final PartyDirectory partyDirectory;
    private final PrescriptionPurchaseItemRepository purchaseItemRepository;
    private final PharmacyProductRepository productRepository;
    private final DispenseAllocationRepository allocationRepository;
    private final PharmacyBatchRepository batchRepository;

    public PrescriptionViewAssembler(PrescriptionItemRepository itemRepository, ItemFactsLoader factsLoader,
                                      PartyDirectory partyDirectory,
                                      PrescriptionPurchaseItemRepository purchaseItemRepository,
                                      PharmacyProductRepository productRepository,
                                      DispenseAllocationRepository allocationRepository,
                                      PharmacyBatchRepository batchRepository) {
        this.purchaseItemRepository = purchaseItemRepository;
        this.productRepository = productRepository;
        this.allocationRepository = allocationRepository;
        this.batchRepository = batchRepository;
        this.itemRepository = itemRepository;
        this.factsLoader = factsLoader;
        this.partyDirectory = partyDirectory;
    }

    public PrescriptionResponse assemble(Prescription prescription) {
        return assemble(List.of(prescription)).get(0);
    }

    public List<PrescriptionResponse> assemble(List<Prescription> prescriptions) {
        if (prescriptions.isEmpty()) {
            return List.of();
        }
        List<UUID> prescriptionIds = prescriptions.stream().map(Prescription::getId).toList();
        Map<UUID, List<PrescriptionItem>> itemsByPrescription = itemRepository
                .findByPrescriptionIdIn(prescriptionIds).stream()
                .collect(Collectors.groupingBy(PrescriptionItem::getPrescriptionId));
        List<PrescriptionItem> allItems = itemsByPrescription.values().stream().flatMap(List::stream).toList();

        ItemFacts facts = factsLoader.load(prescriptions, allItems);
        Map<UUID, List<PrescriptionItemResponse.DispensedLotView>> dispensedLots = dispensedLots(allItems);
        Map<UUID, Patient> patients = partyDirectory
                .patients(prescriptions.stream().map(Prescription::getPatientId).collect(Collectors.toSet()));
        Map<UUID, User> users = partyDirectory.users(staffIdsOn(prescriptions, facts));
        Map<UUID, List<PrescriptionPurchaseItem>> purchasesByPrescription = purchaseItemRepository
                .findByPrescriptionIdIn(prescriptionIds).stream()
                .collect(Collectors.groupingBy(PrescriptionPurchaseItem::getPrescriptionId));
        Map<UUID, String> purchaseProductNames = productNames(purchasesByPrescription);

        return prescriptions.stream().map(prescription -> toResponse(prescription,
                itemsByPrescription.getOrDefault(prescription.getId(), List.of()), facts,
                patients.get(prescription.getPatientId()), users,
                purchasesByPrescription.getOrDefault(prescription.getId(), List.of()), purchaseProductNames,
                dispensedLots))
                .toList();
    }

    private Map<UUID, String> productNames(Map<UUID, List<PrescriptionPurchaseItem>> purchases) {
        Set<UUID> productIds = purchases.values().stream().flatMap(List::stream)
                .map(PrescriptionPurchaseItem::getProductId).filter(id -> id != null).collect(Collectors.toSet());
        if (productIds.isEmpty()) {
            return Map.of();
        }
        return productRepository.findAllById(productIds).stream()
                .collect(Collectors.toMap(PharmacyProduct::getId, PharmacyProduct::getDisplayName));
    }

    private Set<UUID> staffIdsOn(List<Prescription> prescriptions, ItemFacts facts) {
        Set<UUID> staffIds = new HashSet<>();
        prescriptions.forEach(prescription -> staffIds.add(prescription.getPrescriberId()));
        facts.dispensingRecords().values().forEach(record -> staffIds.add(record.getDispensedByUserId()));
        facts.outOfStockRecords().values().forEach(record -> staffIds.add(record.getMarkedByUserId()));
        return staffIds;
    }

    private PrescriptionResponse toResponse(Prescription prescription, List<PrescriptionItem> items,
                                            ItemFacts facts, Patient patient, Map<UUID, User> users,
                                            List<PrescriptionPurchaseItem> purchases,
                                            Map<UUID, String> purchaseProductNames,
                                            Map<UUID, List<PrescriptionItemResponse.DispensedLotView>> dispensedLots) {
        User prescriber = users.get(prescription.getPrescriberId());
        List<PrescriptionItemResponse> itemResponses = items.stream()
                .map(item -> toItemResponse(prescription, item, facts, users, dispensedLots)).toList();
        return new PrescriptionResponse(prescription.getId(), prescription.getSerialNumber(),
                prescription.getVisitId(), prescription.getPatientId(), PartyDirectory.fullName(patient),
                patient.getMpiNumber(), prescription.getFacilityId(), prescription.getPrescriberId(),
                prescriber == null ? null : PartyDirectory.fullName(prescriber),
                prescriber == null ? null : PartyDirectory.registrationNumber(prescriber),
                prescriber == null ? null : prescriber.getContactNumber(),
                prescriber == null ? null : prescriber.getEmail(), prescription.getConsultationId(),
                prescription.getStatus(), itemResponses,
                purchases.stream().map(purchase -> new PrescriptionPurchaseItemResponse(purchase.getId(),
                        purchase.getDrugName(), purchase.getDosage(), purchase.getQuantity(), purchase.getProductId(),
                        purchaseProductNames.get(purchase.getProductId()), purchase.getReason(),
                        purchase.getNote(), purchase.directions())).toList(),
                prescription.getCreatedAt());
    }

    private PrescriptionItemResponse toItemResponse(Prescription prescription, PrescriptionItem item,
                                                    ItemFacts facts, Map<UUID, User> users,
                                                    Map<UUID, List<PrescriptionItemResponse.DispensedLotView>> dispensedLots) {
        DispensingRecord dispensing = facts.dispensingRecords().get(item.getId());
        PrescriptionOutOfStockRecord outOfStock = facts.outOfStockRecords().get(item.getId());
        PrescriptionSubstitution substitution = facts.latestSubstitutions().get(item.getId());
        UUID productId = item.getProductId();
        UUID dispensingProductId = facts.dispensingProductId(item);
        StockFigures stock = stockFigures(prescription, item, facts);
        DrugSchedule schedule = dispensingProductId == null ? null : facts.schedules().get(dispensingProductId);

        return new PrescriptionItemResponse(item.getId(), item.getDrugName(), item.getDosage(), item.getQuantity(),
                item.getStatus(), dispensing == null ? null : dispensing.getDispensedByName(),
                dispensing == null ? null : dispensing.getDispensedByRole(),
                dispensing == null ? null : dispensing.getDispensedBySapcNumber(),
                dispensing == null ? null : dispensing.getDispensedAt(),
                outOfStock == null ? null : nameOf(users, outOfStock.getMarkedByUserId()),
                outOfStock == null ? null : outOfStock.getMarkedAt(),
                outOfStock == null ? null : outOfStock.getNote(), productId, facts.mappingStatus(item),
                facts.productName(productId), dispensingProductId, facts.productName(dispensingProductId),
                item.getDispensedQuantity(), item.getRemainingQuantity(),
                facts.returnedByItem().getOrDefault(item.getId(), 0), stock.available(), stock.status(),
                stock.suggestedLot(), stock.usableLots(), stock.expiredLots(),
                dispensedLots.getOrDefault(item.getId(), List.of()), schedule != null, schedule,
                substitution == null ? null : substitution.getStatus(),
                substitution == null ? null : substitution.getSubstituteProductId(),
                substitution == null ? null : facts.productName(substitution.getSubstituteProductId()),
                item.directions());
    }

    private Map<UUID, List<PrescriptionItemResponse.DispensedLotView>> dispensedLots(List<PrescriptionItem> items) {
        if (items.isEmpty()) {
            return Map.of();
        }
        List<DispenseAllocation> allocations = allocationRepository.findByPrescriptionItemIdInOrderByCreatedAtAsc(
                items.stream().map(PrescriptionItem::getId).toList());
        if (allocations.isEmpty()) {
            return Map.of();
        }
        Map<UUID, PharmacyBatch> batches = batchRepository.findAllById(
                        allocations.stream().map(DispenseAllocation::getBatchId).distinct().toList()).stream()
                .collect(Collectors.toMap(PharmacyBatch::getId, java.util.function.Function.identity()));
        Map<UUID, Map<DispensedLotKey, Integer>> quantities = new LinkedHashMap<>();
        for (DispenseAllocation allocation : allocations) {
            DispensedLotKey key = new DispensedLotKey(allocation.getBatchId(), allocation.getDispensedByName(),
                    allocation.getDispensedByRole(), allocation.getDispensedBySapcNumber());
            quantities.computeIfAbsent(allocation.getPrescriptionItemId(), ignored -> new LinkedHashMap<>())
                    .merge(key, allocation.getQuantity(), Integer::sum);
        }
        Map<UUID, List<PrescriptionItemResponse.DispensedLotView>> result = new LinkedHashMap<>();
        quantities.forEach((itemId, allocationsByTrace) -> result.put(itemId, allocationsByTrace.entrySet().stream()
                .map(entry -> {
                    DispensedLotKey trace = entry.getKey();
                    PharmacyBatch batch = batches.get(trace.batchId());
                    return new PrescriptionItemResponse.DispensedLotView(batch.getId(), batch.getLotNumber(),
                            batch.getExpiryDate(), entry.getValue(), trace.dispensedByName(), trace.dispensedByRole(),
                            trace.dispensedBySapcNumber());
                }).toList()));
        return result;
    }

    private record DispensedLotKey(UUID batchId, String dispensedByName, String dispensedByRole,
                                   String dispensedBySapcNumber) {
    }

    private String nameOf(Map<UUID, User> users, UUID userId) {
        User user = users.get(userId);
        return user == null ? null : PartyDirectory.fullName(user);
    }

    private record StockFigures(long available, StockStatus status, LotView suggestedLot, List<LotView> usableLots,
                                List<LotView> expiredLots) {
        static final StockFigures NOT_APPLICABLE = new StockFigures(0, null, null, List.of(), List.of());
    }

    // Stock only matters for a line that still has something to hand over and
    // a known product to hand it over from. IN_STOCK means the remaining
    // quantity is covered by lots in date; LOW means some, but not enough;
    // NONE means nothing usable ("8 of 20" is LOW, never NONE).
    private StockFigures stockFigures(Prescription prescription, PrescriptionItem item, ItemFacts facts) {
        boolean nothingToDispense = item.getStatus() == PrescriptionStatus.DISPENSED
                || item.getRemainingQuantity() == 0;
        if (nothingToDispense || facts.dispensingProductId(item) == null) {
            return StockFigures.NOT_APPLICABLE;
        }
        StockPicture shelf = facts.shelf(prescription, item);
        long usable = shelf.usableTotal();
        StockStatus status = usable == 0 ? StockStatus.NONE
                : usable < item.getRemainingQuantity() ? StockStatus.LOW : StockStatus.IN_STOCK;
        return new StockFigures(usable, status,
                shelf.suggestedLot().map(LotView::of).orElse(null),
                shelf.usableLots().stream().map(LotView::of).toList(),
                shelf.expiredLots().stream().map(LotView::of).toList());
    }
}
