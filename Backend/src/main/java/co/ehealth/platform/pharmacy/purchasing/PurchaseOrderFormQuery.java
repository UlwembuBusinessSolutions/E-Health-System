package co.ehealth.platform.pharmacy.purchasing;

import co.ehealth.platform.facility.FacilityAccess;
import co.ehealth.platform.pharmacy.demander.CostCentreService;
import co.ehealth.platform.pharmacy.catalogue.ProductPackSizes;
import co.ehealth.platform.pharmacy.purchasing.PurchaseOrderRules.StockLevels;
import co.ehealth.platform.pharmacy.supplier.DefaultSupplierRepository;
import co.ehealth.platform.pharmacy.supplier.DefaultSupplier;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

// What the order form needs: the clinics the person may order for, and for the
// chosen clinic its suppliers (default first), accounts and the account rule;
// the product picker with the clinic's stock levels; and the last order to a
// supplier, to copy.
@Component
public class PurchaseOrderFormQuery {

    static final int MAX_PAGE_SIZE = 50;

    private final EntityManager entityManager;
    private final FacilityAccess facilityAccess;
    private final CostCentreService costCentreService;
    private final DefaultSupplierRepository defaultSupplierRepository;

    public PurchaseOrderFormQuery(EntityManager entityManager, FacilityAccess facilityAccess,
                                  CostCentreService costCentreService,
                                  DefaultSupplierRepository defaultSupplierRepository) {
        this.entityManager = entityManager;
        this.facilityAccess = facilityAccess;
        this.costCentreService = costCentreService;
        this.defaultSupplierRepository = defaultSupplierRepository;
    }

    public record Option(UUID id, String label) {
    }

    /** A clinic the person works at. A closed one (active false) keeps its orders but can't raise new ones. */
    public record Clinic(UUID id, String name, String type, boolean home, boolean active) {
    }

    public record SupplierOption(UUID id, String name, String code, boolean isDefault, boolean hasEmail) {
    }

    public record ClinicOptions(List<SupplierOption> suppliers, List<Option> accounts, boolean accountRequired) {
    }

    public record FormOptions(List<Clinic> clinics, ClinicOptions clinic, List<Option> group1, List<Option> group2,
                              List<Option> contracts) {
    }

    public record ProductFilters(UUID facilityId, UUID supplierId, OrderType orderType, String q, UUID group1Id,
                                 UUID group2Id, UUID contractId, String atc, boolean linkedOnly,
                                 boolean belowMinimumOnly) {
    }

    public record ProductRow(UUID productId, String name, String code, String ecn, String atc, String group1,
                             OrderType orderType, int unitsPerPack, BigDecimal packCost, boolean linked, long onHand,
                             long onOrder, Integer minimum, Integer maximum, Integer suggestedPacks,
                             boolean belowMinimum) {
    }

    public record ProductPage(List<ProductRow> items, int page, int size, long total, boolean hasMore) {
    }

    public record PreviousOrder(UUID id, String number, Instant createdAt, List<PreviousLine> lines) {
    }

    public record PreviousLine(ProductRow product, int packs) {
    }

    @Transactional(readOnly = true)
    public FormOptions options(UUID viewerId, UUID facilityId) {
        Set<UUID> scope = facilityAccess.facilityIds(viewerId);
        ClinicOptions clinic = null;
        if (facilityId != null) {
            facilityAccess.require(viewerId, facilityId);
            clinic = clinicOptions(facilityId);
        }
        return new FormOptions(clinics(viewerId, scope), clinic, lookups("GROUP_1"), lookups("GROUP_2"),
                lookups("CONTRACT"));
    }

    @Transactional(readOnly = true)
    public ProductPage products(UUID viewerId, ProductFilters filters, int page, int size) {
        facilityAccess.require(viewerId, filters.facilityId());
        int pageSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        int pageNo = Math.max(page, 0);
        Map<String, Object> params = new HashMap<>();
        String rowsSql = productRowsSql(filters, params);
        long total = ((Number) bind(entityManager.createNativeQuery("SELECT COUNT(*) FROM (" + rowsSql + ") x"), params)
                .getSingleResult()).longValue();
        @SuppressWarnings("unchecked")
        List<Object[]> rows = bind(entityManager.createNativeQuery("SELECT * FROM (" + rowsSql + ") x"
                + " ORDER BY x.below_min DESC, x.name, x.id LIMIT :limit OFFSET :offset"), params)
                .setParameter("limit", pageSize).setParameter("offset", pageNo * pageSize).getResultList();
        return new ProductPage(rows.stream().map(PurchaseOrderFormQuery::productRow).toList(), pageNo, pageSize,
                total, (long) (pageNo + 1) * pageSize < total);
    }

    /** The clinic's most recent order to this supplier (not cancelled or declined), to copy into a new one. */
    @Transactional(readOnly = true)
    public Optional<PreviousOrder> previous(UUID viewerId, UUID facilityId, UUID supplierId) {
        facilityAccess.require(viewerId, facilityId);
        @SuppressWarnings("unchecked")
        List<Object[]> orders = entityManager.createNativeQuery("SELECT o.id, o.po_number, o.created_at"
                        + " FROM pharmacy_purchase_orders o WHERE o.facility_id = :facility AND o.supplier_id = :supplier"
                        + " AND o.status NOT IN ('CANCELLED', 'DECLINED') ORDER BY o.created_at DESC, o.id DESC LIMIT 1")
                .setParameter("facility", facilityId).setParameter("supplier", supplierId).getResultList();
        if (orders.isEmpty()) {
            return Optional.empty();
        }
        UUID orderId = (UUID) orders.getFirst()[0];
        @SuppressWarnings("unchecked")
        List<Object[]> lines = entityManager.createNativeQuery("SELECT l.product_id, COALESCE(l.approved_packs, l.packs)"
                        + " FROM pharmacy_purchase_order_lines l JOIN pharmacy_products p ON p.id = l.product_id"
                        + " WHERE l.purchase_order_id = :order AND p.active AND COALESCE(l.approved_packs, l.packs) > 0"
                        + " ORDER BY l.line_no")
                .setParameter("order", orderId).getResultList();
        Map<UUID, Integer> packsByProduct = new HashMap<>();
        lines.forEach(r -> packsByProduct.put((UUID) r[0], ((Number) r[1]).intValue()));
        ProductFilters filters = new ProductFilters(facilityId, supplierId, null, null, null, null, null, null, false,
                false);
        Map<String, Object> params = new HashMap<>();
        String sql = productRowsSql(filters, params);
        List<PreviousLine> previousLines = new ArrayList<>();
        if (!packsByProduct.isEmpty()) {
            params.put("ids", packsByProduct.keySet());
            @SuppressWarnings("unchecked")
            List<Object[]> rows = bind(entityManager.createNativeQuery("SELECT * FROM (" + sql + ") x"
                    + " WHERE x.id IN (:ids) ORDER BY x.name"), params).getResultList();
            for (Object[] r : rows) {
                ProductRow row = productRow(r);
                previousLines.add(new PreviousLine(row, packsByProduct.get(row.productId())));
            }
        }
        Object[] order = orders.getFirst();
        return Optional.of(new PreviousOrder(orderId, (String) order[1], PurchaseOrderListQuery.instant(order[2]),
                previousLines));
    }

    private List<Clinic> clinics(UUID viewerId, Set<UUID> scope) {
        if (scope.isEmpty()) {
            return List.of();
        }
        @SuppressWarnings("unchecked")
        List<Object[]> rows = entityManager.createNativeQuery("SELECT f.id, f.name, f.type,"
                        + " f.id = (SELECT u.facility_id FROM users u WHERE u.id = :viewer), f.active"
                        + " FROM facilities f WHERE f.id IN (:scope) ORDER BY f.active DESC, f.name")
                .setParameter("viewer", viewerId).setParameter("scope", scope).getResultList();
        return rows.stream().map(r -> new Clinic((UUID) r[0], (String) r[1], (String) r[2], Boolean.TRUE.equals(r[3]),
                Boolean.TRUE.equals(r[4]))).toList();
    }

    private ClinicOptions clinicOptions(UUID facilityId) {
        UUID defaultSupplierId = defaultSupplierRepository.findById(facilityId).map(DefaultSupplier::getSupplierId)
                .orElse(null);
        @SuppressWarnings("unchecked")
        List<Object[]> suppliers = entityManager.createNativeQuery("SELECT s.id, s.name, s.code,"
                        + " s.email IS NOT NULL AND s.email <> ''"
                        + " FROM pharmacy_suppliers s WHERE s.status = 'ACTIVE'"
                        + " AND (s.facility_id = :facility OR s.facility_id IS NULL) ORDER BY s.name")
                .setParameter("facility", facilityId).getResultList();
        List<SupplierOption> options = new ArrayList<>(suppliers.stream()
                .map(r -> new SupplierOption((UUID) r[0], (String) r[1], (String) r[2], r[0].equals(defaultSupplierId),
                        Boolean.TRUE.equals(r[3]))).toList());
        options.sort((a, b) -> Boolean.compare(b.isDefault(), a.isDefault()));
        List<Option> accounts = costCentreService.list(facilityId).stream().filter(c -> c.isActive())
                .map(c -> new Option(c.getId(), c.details().accountNumber() + " · " + c.details().name())).toList();
        return new ClinicOptions(options, accounts, costCentreService.requiresCostCentre(facilityId));
    }

    private List<Option> lookups(String listCode) {
        @SuppressWarnings("unchecked")
        List<Object[]> rows = entityManager.createNativeQuery("SELECT l.id, l.label FROM pharmacy_catalogue_lookups l"
                        + " WHERE l.list_code = :list AND l.active ORDER BY l.sort_order, l.label")
                .setParameter("list", listCode).getResultList();
        return rows.stream().map(r -> new Option((UUID) r[0], (String) r[1])).toList();
    }

    // Active products with the clinic's stock levels, as one row each. Filters
    // that need the computed stock run in the outer query (x.*).
    private static String productRowsSql(ProductFilters f, Map<String, Object> params) {
        params.put("facility", f.facilityId());
        params.put("excludeOrder", PurchaseOrderProducts.NO_ORDER);
        params.put("supplier", f.supplierId() == null ? PurchaseOrderProducts.NO_ORDER : f.supplierId());
        StringBuilder where = new StringBuilder(" WHERE p.active");
        if (f.orderType() != null) {
            where.append(" AND (c.order_type = :orderType OR c.order_type IS NULL)");
            params.put("orderType", f.orderType().name());
        }
        if (f.q() != null && !f.q().isBlank()) {
            where.append(" AND (LOWER(p.display_name) LIKE :q ESCAPE '\\' OR LOWER(p.code) LIKE :q ESCAPE '\\'"
                    + " OR LOWER(COALESCE(c.ecn, '')) LIKE :q ESCAPE '\\' OR LOWER(COALESCE(c.atc_code, '')) LIKE :q ESCAPE '\\')");
            params.put("q", "%" + f.q().trim().toLowerCase(Locale.ROOT).replace("\\", "\\\\").replace("%", "\\%")
                    .replace("_", "\\_") + "%");
        }
        if (f.group1Id() != null) {
            where.append(" AND c.group1_id = :group1");
            params.put("group1", f.group1Id());
        }
        if (f.group2Id() != null) {
            where.append(" AND c.group2_id = :group2");
            params.put("group2", f.group2Id());
        }
        if (f.contractId() != null) {
            where.append(" AND c.contract_id = :contract");
            params.put("contract", f.contractId());
        }
        if (f.atc() != null && !f.atc().isBlank()) {
            where.append(" AND UPPER(COALESCE(c.atc_code, '')) LIKE :atc");
            params.put("atc", f.atc().trim().toUpperCase(Locale.ROOT).replace("%", "").replace("_", "") + "%");
        }
        String inner = "SELECT p.id, p.display_name AS name, p.code, c.ecn, c.atc_code, g1.label AS group1,"
                + " c.order_type, p.base_unit, COALESCE(c.pack_size, p.pack_size) AS pack_size,"
                + " COALESCE(c.pack_cost, 0) AS pack_cost,"
                + " EXISTS (SELECT 1 FROM pharmacy_supplier_products sp WHERE sp.product_id = p.id"
                + "         AND sp.supplier_id = :supplier) AS linked,"
                + " " + PurchaseOrderProducts.onHandSql() + " AS on_hand,"
                + " " + PurchaseOrderProducts.onOrderSql() + " AS on_order,"
                + " fp.reorder_threshold AS minimum, fp.target_quantity AS maximum"
                + " FROM pharmacy_products p LEFT JOIN pharmacy_product_catalogue c ON c.product_id = p.id"
                + " LEFT JOIN pharmacy_catalogue_lookups g1 ON g1.id = c.group1_id"
                + PurchaseOrderProducts.stockingJoin() + where;
        StringBuilder outer = new StringBuilder("SELECT y.*, (y.minimum IS NOT NULL AND y.on_hand + y.on_order"
                + " <= y.minimum) AS below_min FROM (" + inner + ") y WHERE TRUE");
        if (f.linkedOnly()) {
            outer.append(" AND y.linked");
        }
        if (f.belowMinimumOnly()) {
            outer.append(" AND y.minimum IS NOT NULL AND y.on_hand + y.on_order <= y.minimum");
        }
        return outer.toString();
    }

    private static ProductRow productRow(Object[] r) {
        int unitsPerPack = ProductPackSizes.unitsPerPack((String) r[7], PurchaseOrderProducts.toDecimal(r[8]));
        StockLevels levels = new StockLevels(((Number) r[11]).longValue(), ((Number) r[12]).longValue(),
                PurchaseOrderProducts.toInteger(r[13]), PurchaseOrderProducts.toInteger(r[14]));
        return new ProductRow((UUID) r[0], (String) r[1], (String) r[2], (String) r[3], (String) r[4], (String) r[5],
                r[6] == null || "INTERNAL".equals(r[6]) ? null : OrderType.valueOf((String) r[6]), unitsPerPack,
                PurchaseOrderProducts.toDecimal(r[9]), Boolean.TRUE.equals(r[10]), levels.onHand(), levels.onOrder(),
                levels.minimum(), levels.maximum(), PurchaseOrderRules.suggestedPacks(levels, unitsPerPack),
                PurchaseOrderRules.isBelowMinimum(levels));
    }

    private static Query bind(Query query, Map<String, Object> params) {
        params.forEach(query::setParameter);
        return query;
    }
}
