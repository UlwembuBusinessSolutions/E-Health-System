package co.ehealth.platform.pharmacy.reorder;

import co.ehealth.platform.pharmacy.catalogue.ProductPackSizes;
import co.ehealth.platform.pharmacy.purchasing.StockOnOrder;
import co.ehealth.platform.pharmacy.stock.PharmacyFacilityProduct;
import co.ehealth.platform.pharmacy.stock.PharmacyFacilityProductRepository;
import co.ehealth.platform.pharmacy.stock.PharmacyProduct;
import co.ehealth.platform.pharmacy.stock.PharmacyProductRepository;
import co.ehealth.platform.pharmacy.supplier.PharmacySupplier;
import co.ehealth.platform.pharmacy.supplier.PharmacySupplierProduct;
import co.ehealth.platform.pharmacy.supplier.PharmacySupplierProductRepository;
import co.ehealth.platform.pharmacy.supplier.SupplierService;
import org.springframework.stereotype.Service;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

// Builds one supplier's order sheet for one facility. Only products on the
// supplier's order list AND in the facility's assortment appear — a product
// the facility never stocks must not show up as "out of stock" there. Stock
// comes from batched queries, never one per product. The suggestion fills up
// to the maximum counting stock already on order, and pack sizes follow the
// rule purchase orders price by (ProductPackSizes), so a suggestion turns into
// the same packs on the order and never takes the clinic above its maximum.
// The Low/Out status is about the shelf, so it looks at stock on hand only.
@Service
public class ReorderService {

    private final SupplierService supplierService;
    private final PharmacySupplierProductRepository supplierProductRepository;
    private final PharmacyProductRepository productRepository;
    private final PharmacyFacilityProductRepository facilityProductRepository;
    private final FacilityOnHand facilityOnHand;
    private final ProductPackSizes packSizes;
    private final StockOnOrder stockOnOrder;

    public ReorderService(SupplierService supplierService,
                          PharmacySupplierProductRepository supplierProductRepository,
                          PharmacyProductRepository productRepository,
                          PharmacyFacilityProductRepository facilityProductRepository,
                          FacilityOnHand facilityOnHand, ProductPackSizes packSizes, StockOnOrder stockOnOrder) {
        this.supplierService = supplierService;
        this.supplierProductRepository = supplierProductRepository;
        this.productRepository = productRepository;
        this.facilityProductRepository = facilityProductRepository;
        this.facilityOnHand = facilityOnHand;
        this.packSizes = packSizes;
        this.stockOnOrder = stockOnOrder;
    }

    /** unitsPerPack: stock units in one pack, as a purchase order counts them. onOrder: units still coming. */
    public record ReorderLine(PharmacyProduct product, int unitsPerPack, long onHand, long onOrder,
                              Integer reorderThreshold, Integer targetQuantity, int suggestedQuantity,
                              ReorderStatus status) {
    }

    public record ReorderSheet(PharmacySupplier supplier, List<ReorderLine> lines) {
    }

    public ReorderSheet buildSheet(UUID supplierId, UUID facilityId) {
        PharmacySupplier supplier = supplierService.get(supplierId);
        List<UUID> linkedProductIds = supplierProductRepository.findBySupplierId(supplierId).stream()
                .map(PharmacySupplierProduct::getProductId).toList();
        Map<UUID, PharmacyFacilityProduct> assortmentByProduct = facilityProductRepository
                .findByFacilityIdAndActiveTrue(facilityId).stream()
                .collect(Collectors.toMap(PharmacyFacilityProduct::getProductId, Function.identity()));
        Map<UUID, Long> onHandByProduct = facilityOnHand.byProduct(facilityId);
        Map<UUID, Integer> unitsPerPack = packSizes.forProducts(linkedProductIds);
        Map<UUID, Long> onOrderByProduct = stockOnOrder.byProduct(facilityId);

        List<ReorderLine> lines = productRepository.findAllById(linkedProductIds).stream()
                .filter(PharmacyProduct::isActive)
                .filter(product -> assortmentByProduct.containsKey(product.getId()))
                .map(product -> toLine(product, unitsPerPack.getOrDefault(product.getId(), 1),
                        assortmentByProduct.get(product.getId()), onHandByProduct.getOrDefault(product.getId(), 0L),
                        onOrderByProduct.getOrDefault(product.getId(), 0L)))
                .sorted(Comparator.comparing(ReorderLine::status)
                        .thenComparing(line -> line.product().getDisplayName(), String.CASE_INSENSITIVE_ORDER))
                .toList();
        return new ReorderSheet(supplier, lines);
    }

    private ReorderLine toLine(PharmacyProduct product, int unitsPerPack, PharmacyFacilityProduct assortment,
                               long onHand, long onOrder) {
        int suggested = ReorderSuggestion.suggestedQuantity(assortment.getTargetQuantity(), onHand + onOrder,
                unitsPerPack);
        return new ReorderLine(product, unitsPerPack, onHand, onOrder, assortment.getReorderThreshold(),
                assortment.getTargetQuantity(), suggested,
                ReorderSuggestion.statusOf(onHand, assortment.getReorderThreshold()));
    }
}
