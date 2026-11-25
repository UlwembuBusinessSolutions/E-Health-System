package co.ehealth.platform.pharmacy.purchasing;

import co.ehealth.platform.facility.Facility;
import co.ehealth.platform.facility.FacilityAccess;
import co.ehealth.platform.facility.FacilityRepository;
import co.ehealth.platform.pharmacy.receiving.ReceiptUsageLookup;
import co.ehealth.platform.pharmacy.stock.PharmacyProduct;
import co.ehealth.platform.pharmacy.stock.PharmacyProductRepository;
import co.ehealth.platform.pharmacy.stock.PharmacyReceipt;
import co.ehealth.platform.pharmacy.stock.PharmacyReceiptLine;
import co.ehealth.platform.pharmacy.stock.PharmacyReceiptLineRepository;
import co.ehealth.platform.pharmacy.stock.PharmacyReceiptRepository;
import co.ehealth.platform.pharmacy.stock.PharmacyStockTransaction;
import co.ehealth.platform.pharmacy.stock.PharmacyStockTransactionRepository;
import co.ehealth.platform.pharmacy.stock.ReceiptFlagReason;
import co.ehealth.platform.pharmacy.supplier.PharmacySupplier;
import co.ehealth.platform.pharmacy.supplier.SupplierService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

// What the receiving screens read: the receive form for one order (what is
// still owed per line), one GRN (for its page and print), and the GRN list.
// Packs are whole packs: a GRN line's units divided by the order line's pack size.
@Component
public class PurchaseOrderReceivingQuery {

    static final int MAX_PAGE_SIZE = 100;

    private final PurchaseOrderRepository orderRepository;
    private final PharmacyReceiptRepository receiptRepository;
    private final PharmacyReceiptLineRepository receiptLineRepository;
    private final PharmacyStockTransactionRepository transactionRepository;
    private final PharmacyProductRepository productRepository;
    private final ReceiptUsageLookup usageLookup;
    private final FacilityAccess facilityAccess;
    private final FacilityRepository facilityRepository;
    private final SupplierService supplierService;
    private final EntityManager entityManager;
    private final Clock clock;

    public PurchaseOrderReceivingQuery(PurchaseOrderRepository orderRepository, PharmacyReceiptRepository receiptRepository,
                                       PharmacyReceiptLineRepository receiptLineRepository,
                                       PharmacyStockTransactionRepository transactionRepository,
                                       PharmacyProductRepository productRepository, ReceiptUsageLookup usageLookup,
                                       FacilityAccess facilityAccess, FacilityRepository facilityRepository,
                                       SupplierService supplierService, EntityManager entityManager, Clock clock) {
        this.orderRepository = orderRepository;
        this.receiptRepository = receiptRepository;
        this.receiptLineRepository = receiptLineRepository;
        this.transactionRepository = transactionRepository;
        this.productRepository = productRepository;
        this.usageLookup = usageLookup;
        this.facilityAccess = facilityAccess;
        this.facilityRepository = facilityRepository;
        this.supplierService = supplierService;
        this.entityManager = entityManager;
        this.clock = clock;
    }

    // ---------------------------------------------------------------- the receive form

    public record FormLine(UUID lineId, int lineNo, UUID productId, String productName, String productCode,
                           int unitsPerPack, int approvedPacks, int receivedPacks, int owedPacks, BigDecimal packCost,
                           boolean expiryTracked, boolean coldChain, boolean serialTracked) {
    }

    public record ReceiveForm(UUID orderId, String number, PurchaseOrderStatus status, DeliveryStatus deliveryStatus,
                              UUID facilityId, String clinic, UUID supplierId, String supplier, String supplierCode,
                              OrderType orderType, String voucherNumber, LocalDate expectedDelivery, boolean overdue,
                              Instant postedAt, String postedByName, long version, List<FormLine> lines,
                              boolean canReceive, String blockedReason) {
    }

    @Transactional(readOnly = true)
    public ReceiveForm receiveForm(UUID orderId, UUID viewerId, boolean canManage) {
        PurchaseOrder order = orderRepository.findById(orderId).orElseThrow(PurchaseOrderNotFoundException::new);
        facilityAccess.require(viewerId, order.getFacilityId());
        Facility clinic = facilityRepository.findById(order.getFacilityId()).orElseThrow();
        PharmacySupplier supplier = supplierService.get(order.getSupplierId());
        Map<UUID, PharmacyProduct> products = products(order);
        List<FormLine> lines = order.getLines().stream().filter(line -> line.effectivePacks() > 0).map(line -> {
            PharmacyProduct product = products.get(line.getProductId());
            return new FormLine(line.getId(), line.getLineNo(), line.getProductId(),
                    product == null ? "Unknown product" : product.getDisplayName(), product == null ? null : product.getCode(),
                    line.getPackSize(), line.effectivePacks(), line.receivedPacks(), line.outstandingPacks(), line.getPackCost(),
                    product != null && product.isExpiryTracked(), product != null && product.isColdChain(),
                    product != null && product.isSerialTracked());
        }).toList();
        LocalDate today = LocalDate.now(clock.withZone(ZoneId.of(clinic.getTimezone())));
        boolean overdue = order.getExpectedDelivery() != null && order.getExpectedDelivery().isBefore(today);
        return new ReceiveForm(order.getId(), order.getNumber(), order.getStatus(), order.getDeliveryStatus(),
                clinic.getId(), clinic.getName(), supplier.getId(), supplier.getName(), supplier.getCode(),
                order.getOrderType(), order.getVoucherNumber(), order.getExpectedDelivery(), overdue && owed(order),
                order.getPostedAt(), order.getPostedByName(), order.getVersion(), lines,
                blockedReason(order, clinic, canManage) == null, blockedReason(order, clinic, canManage));
    }

    private static boolean owed(PurchaseOrder order) {
        return order.getStatus() == PurchaseOrderStatus.POSTED && (order.getDeliveryStatus() == DeliveryStatus.AWAITING
                || order.getDeliveryStatus() == DeliveryStatus.PART_RECEIVED);
    }

    private static String blockedReason(PurchaseOrder order, Facility clinic, boolean canManage) {
        if (order.getStatus() != PurchaseOrderStatus.POSTED) {
            return "Only a posted order can be received. " + order.getNumber() + " is "
                    + order.getStatus().name().toLowerCase(Locale.ROOT).replace('_', ' ') + ".";
        }
        if (order.getDeliveryStatus() == DeliveryStatus.RECEIVED) {
            return order.getNumber() + " has been received in full.";
        }
        if (order.getDeliveryStatus() == DeliveryStatus.CLOSED_SHORT) {
            return order.getNumber() + " was closed short, so nothing more can be received against it.";
        }
        if (!clinic.isActive()) {
            return clinic.getName() + " is closed, so it can't receive stock.";
        }
        if (!canManage) {
            return "You can view this order, but receiving stock needs Pharmacy manage access.";
        }
        return null;
    }

    // ---------------------------------------------------------------- one GRN

    public record GrnBatch(String lotNumber, LocalDate expiryDate, int deliveredPacks, int acceptedPacks,
                           int rejectedPacks, ReceiptFlagReason flagReason, String flagNote, BigDecimal temperatureC,
                           Boolean coldBoxIntact, BigDecimal invoicePackCost) {
    }

    public record GrnLine(UUID orderLineId, int lineNo, String productName, String productCode, int unitsPerPack,
                          int approvedPacks, BigDecimal packCost, int acceptedPacks, int rejectedPacks, BigDecimal value,
                          int receivedPacksToDate, int owedPacksNow, boolean priceDiffers, List<GrnBatch> batches) {
    }

    public record Grn(UUID id, String number, boolean reversed, Instant receivedAt, String receivedByName,
                      String checkedByName, String invoiceNumber, Instant reversedAt, String reversedByName,
                      String reversalReason, UUID facilityId, String clinic, String supplier, String supplierCode,
                      UUID orderId, String orderNumber, String voucherNumber, OrderType orderType,
                      DeliveryStatus orderDeliveryStatus, LocalDate expectedDelivery, int orderOwedPacks, List<GrnLine> lines,
                      int acceptedPacks, int rejectedPacks, BigDecimal value, boolean canReverse,
                      String reverseBlockedReason) {
    }

    @Transactional(readOnly = true)
    public Grn grn(UUID receiptId, UUID viewerId, boolean canManage) {
        PharmacyReceipt receipt = receiptRepository.findById(receiptId)
                .filter(r -> r.getPurchaseOrderId() != null).orElseThrow(GrnNotFoundException::new);
        facilityAccess.require(viewerId, receipt.getFacilityId());
        PurchaseOrder order = orderRepository.findById(receipt.getPurchaseOrderId()).orElseThrow(PurchaseOrderNotFoundException::new);
        List<PharmacyReceiptLine> receiptLines = receiptLineRepository.findByReceiptId(receipt.getId());
        Map<UUID, PurchaseOrderLine> orderLines = order.getLines().stream()
                .collect(Collectors.toMap(PurchaseOrderLine::getId, Function.identity()));
        Map<UUID, PharmacyProduct> products = products(order);
        Map<UUID, List<PharmacyReceiptLine>> byOrderLine = new LinkedHashMap<>();
        receiptLines.stream().filter(l -> orderLines.containsKey(l.getPurchaseOrderLineId()))
                .sorted((a, b) -> Integer.compare(orderLines.get(a.getPurchaseOrderLineId()).getLineNo(),
                        orderLines.get(b.getPurchaseOrderLineId()).getLineNo()))
                .forEach(l -> byOrderLine.computeIfAbsent(l.getPurchaseOrderLineId(), k -> new ArrayList<>()).add(l));
        List<GrnLine> lines = new ArrayList<>();
        int accepted = 0;
        int rejected = 0;
        BigDecimal value = BigDecimal.ZERO;
        for (Map.Entry<UUID, List<PharmacyReceiptLine>> entry : byOrderLine.entrySet()) {
            PurchaseOrderLine orderLine = orderLines.get(entry.getKey());
            PharmacyProduct product = products.get(orderLine.getProductId());
            int size = orderLine.getPackSize();
            List<GrnBatch> batches = entry.getValue().stream().map(l -> new GrnBatch(l.getLotNumber(), l.getExpiryDate(),
                    (l.getBaseQuantity() + l.getRejectedQuantity()) / size, l.getBaseQuantity() / size,
                    l.getRejectedQuantity() / size, l.getFlagReason(), l.getFlagNote(), l.getTemperatureC(),
                    l.getColdBoxIntact(), l.getInvoicePackCost())).toList();
            int lineAccepted = batches.stream().mapToInt(GrnBatch::acceptedPacks).sum();
            int lineRejected = batches.stream().mapToInt(GrnBatch::rejectedPacks).sum();
            BigDecimal lineValue = orderLine.getPackCost().multiply(BigDecimal.valueOf(lineAccepted));
            boolean priceDiffers = batches.stream().anyMatch(b -> b.invoicePackCost() != null
                    && b.invoicePackCost().compareTo(orderLine.getPackCost()) != 0);
            lines.add(new GrnLine(orderLine.getId(), orderLine.getLineNo(),
                    product == null ? "Unknown product" : product.getDisplayName(), product == null ? null : product.getCode(),
                    size, orderLine.effectivePacks(), orderLine.getPackCost(), lineAccepted, lineRejected, lineValue,
                    orderLine.receivedPacks(), order.getStatus() == PurchaseOrderStatus.POSTED ? orderLine.outstandingPacks() : 0,
                    priceDiffers, batches));
            accepted += lineAccepted;
            rejected += lineRejected;
            value = value.add(lineValue);
        }
        String reverseBlocked = reverseBlockedReason(receipt, receiptLines, canManage);
        String reversalReason = receipt.getReversalTransactionId() == null ? null
                : transactionRepository.findById(receipt.getReversalTransactionId()).map(PharmacyStockTransaction::getReason).orElse(null);
        PharmacySupplier supplier = receipt.getSupplierId() == null ? null : supplierService.get(receipt.getSupplierId());
        return new Grn(receipt.getId(), receipt.getReceiptNumber(), receipt.isReversed(), receipt.getCreatedAt(),
                receipt.getCreatedByName(), receipt.getCheckedByName(), receipt.getInvoiceNumber(), receipt.getReversedAt(),
                receipt.getReversedByName(), reversalReason, receipt.getFacilityId(),
                facilityRepository.findById(receipt.getFacilityId()).map(Facility::getName).orElse(null),
                supplier == null ? receipt.getSupplierName() : supplier.getName(), supplier == null ? null : supplier.getCode(),
                order.getId(), order.getNumber(), order.getVoucherNumber(), order.getOrderType(), order.getDeliveryStatus(),
                order.getExpectedDelivery(), owed(order) ? order.getLines().stream().mapToInt(PurchaseOrderLine::outstandingPacks).sum() : 0,
                lines, accepted, rejected, value, reverseBlocked == null, reverseBlocked);
    }

    // The receipt reversal refuses once any of the stock has been used; the
    // page says so up front instead of offering a button that can only fail.
    private String reverseBlockedReason(PharmacyReceipt receipt, List<PharmacyReceiptLine> lines, boolean canManage) {
        if (receipt.isReversed()) {
            return "This GRN has already been reversed.";
        }
        if (!canManage) {
            return "Reversing a GRN needs Pharmacy manage access.";
        }
        boolean used = usageLookup.usedQuantityByLineId(List.of(receipt), lines).values().stream().anyMatch(q -> q > 0);
        return used ? "Some of this stock has already been dispensed, issued or adjusted, so the GRN can't be reversed. "
                + "Correct it with a stock adjustment instead." : null;
    }

    private Map<UUID, PharmacyProduct> products(PurchaseOrder order) {
        return productRepository.findAllById(order.getLines().stream().map(PurchaseOrderLine::getProductId).toList())
                .stream().collect(Collectors.toMap(PharmacyProduct::getId, Function.identity()));
    }

    // ---------------------------------------------------------------- the GRN list

    public record GrnFilters(UUID facilityId, UUID supplierId, String status, LocalDate from, LocalDate to, String q) {
    }

    public record GrnRow(UUID id, String number, Instant receivedAt, String receivedByName, String invoiceNumber,
                         boolean reversed, String clinic, String supplier, String supplierCode, UUID orderId,
                         String orderNumber, String voucherNumber, OrderType orderType, DeliveryStatus orderDeliveryStatus,
                         int lines, int packs, int rejectedPacks, BigDecimal value) {
    }

    public record GrnPage(List<GrnRow> items, int page, int size, long total, boolean hasMore, Map<String, Long> counts,
                          BigDecimal postedValue) {
    }

    private static final String GRN_FROM = " FROM pharmacy_receipts r"
            + " JOIN pharmacy_purchase_orders o ON o.id = r.purchase_order_id"
            + " JOIN facilities f ON f.id = r.facility_id"
            + " LEFT JOIN pharmacy_suppliers s ON s.id = r.supplier_id";

    /** Accepted packs and their value at the order's pack cost, rejected packs, and lines, per receipt. */
    private static final String GRN_TOTALS = " LEFT JOIN LATERAL (SELECT"
            + " COUNT(DISTINCT rl.purchase_order_line_id) FILTER (WHERE rl.base_quantity > 0) AS lines,"
            + " COALESCE(SUM(rl.base_quantity / ol.pack_size), 0) AS packs,"
            + " COALESCE(SUM(rl.rejected_quantity / ol.pack_size), 0) AS rejected,"
            + " COALESCE(SUM((rl.base_quantity / ol.pack_size) * ol.pack_cost), 0) AS value"
            + " FROM pharmacy_receipt_lines rl JOIN pharmacy_purchase_order_lines ol ON ol.id = rl.purchase_order_line_id"
            + " WHERE rl.receipt_id = r.id) t ON TRUE";

    @Transactional(readOnly = true)
    public GrnPage grns(GrnFilters filters, Set<UUID> scope, int page, int size) {
        int pageSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        int pageNo = Math.max(page, 0);
        Map<String, Long> counts = new LinkedHashMap<>();
        counts.put("ALL", 0L);
        counts.put("POSTED", 0L);
        counts.put("REVERSED", 0L);
        if (scope.isEmpty() || (filters.facilityId() != null && !scope.contains(filters.facilityId()))) {
            return new GrnPage(List.of(), pageNo, pageSize, 0, false, counts, BigDecimal.ZERO);
        }
        Map<String, Object> params = new HashMap<>();
        String where = grnWhere(filters, scope, params);
        @SuppressWarnings("unchecked")
        List<Object[]> countRows = bind(entityManager.createNativeQuery("SELECT r.status, COUNT(*), COALESCE(SUM(t.value), 0)"
                + GRN_FROM + GRN_TOTALS + " WHERE " + where + " GROUP BY r.status"), params).getResultList();
        BigDecimal postedValue = BigDecimal.ZERO;
        long all = 0;
        for (Object[] r : countRows) {
            long n = ((Number) r[1]).longValue();
            counts.put((String) r[0], n);
            all += n;
            if ("POSTED".equals(r[0])) {
                postedValue = PurchaseOrderProducts.toDecimal(r[2]);
            }
        }
        counts.put("ALL", all);
        String statusClause = filters.status() == null || filters.status().isBlank() || "ALL".equals(filters.status()) ? ""
                : " AND r.status = " + ("REVERSED".equals(filters.status()) ? "'REVERSED'" : "'POSTED'");
        long total = ((Number) bind(entityManager.createNativeQuery("SELECT COUNT(*)" + GRN_FROM + " WHERE " + where + statusClause),
                params).getSingleResult()).longValue();
        @SuppressWarnings("unchecked")
        List<Object[]> rows = bind(entityManager.createNativeQuery("SELECT r.id, r.receipt_number, r.created_at, r.created_by_name,"
                + " r.invoice_number, r.status, f.name, COALESCE(s.name, r.supplier_name), s.code, o.id, o.po_number,"
                + " o.voucher_number, o.order_type, o.delivery_status, t.lines, t.packs, t.rejected, t.value"
                + GRN_FROM + GRN_TOTALS + " WHERE " + where + statusClause
                + " ORDER BY r.created_at DESC, r.id DESC LIMIT :limit OFFSET :offset"), params)
                .setParameter("limit", pageSize).setParameter("offset", pageNo * pageSize).getResultList();
        List<GrnRow> items = new ArrayList<>(rows.size());
        for (Object[] r : rows) {
            items.add(new GrnRow((UUID) r[0], (String) r[1], PurchaseOrderListQuery.instant(r[2]), (String) r[3], (String) r[4],
                    "REVERSED".equals(r[5]), (String) r[6], (String) r[7], (String) r[8], (UUID) r[9], (String) r[10],
                    (String) r[11], r[12] == null ? null : OrderType.valueOf((String) r[12]),
                    DeliveryStatus.valueOf((String) r[13]), ((Number) r[14]).intValue(), ((Number) r[15]).intValue(),
                    ((Number) r[16]).intValue(), PurchaseOrderProducts.toDecimal(r[17])));
        }
        return new GrnPage(items, pageNo, pageSize, total, (long) (pageNo + 1) * pageSize < total, counts, postedValue);
    }

    private static String grnWhere(GrnFilters f, Set<UUID> scope, Map<String, Object> params) {
        StringBuilder where = new StringBuilder("r.facility_id IN (:scope)");
        params.put("scope", scope);
        if (f.facilityId() != null) {
            where.append(" AND r.facility_id = :facility");
            params.put("facility", f.facilityId());
        }
        if (f.supplierId() != null) {
            where.append(" AND r.supplier_id = :supplier");
            params.put("supplier", f.supplierId());
        }
        if (f.from() != null) {
            where.append(" AND CAST(r.created_at AT TIME ZONE f.timezone AS date) >= :fromDay");
            params.put("fromDay", f.from());
        }
        if (f.to() != null) {
            where.append(" AND CAST(r.created_at AT TIME ZONE f.timezone AS date) <= :toDay");
            params.put("toDay", f.to());
        }
        if (f.q() != null && !f.q().isBlank()) {
            where.append(" AND (LOWER(r.receipt_number) LIKE :q ESCAPE '\\' OR LOWER(o.po_number) LIKE :q ESCAPE '\\'"
                    + " OR LOWER(COALESCE(o.voucher_number, '')) LIKE :q ESCAPE '\\' OR LOWER(COALESCE(r.invoice_number, '')) LIKE :q ESCAPE '\\'"
                    + " OR LOWER(COALESCE(s.name, r.supplier_name, '')) LIKE :q ESCAPE '\\')");
            params.put("q", "%" + f.q().trim().toLowerCase(Locale.ROOT).replace("\\", "\\\\").replace("%", "\\%")
                    .replace("_", "\\_") + "%");
        }
        return where.toString();
    }

    private static Query bind(Query query, Map<String, Object> params) {
        params.forEach(query::setParameter);
        return query;
    }
}
