package co.ehealth.platform.pharmacy.purchasing;

import co.ehealth.platform.facility.Facility;
import co.ehealth.platform.facility.FacilityAccess;
import co.ehealth.platform.facility.FacilityRepository;
import co.ehealth.platform.pharmacy.PharmacyPeople;
import co.ehealth.platform.pharmacy.PharmacyPeople.Recipient;
import co.ehealth.platform.pharmacy.demander.CostCentreRepository;
import co.ehealth.platform.pharmacy.demander.CostCentreService;
import co.ehealth.platform.pharmacy.stock.PharmacyReceipt;
import co.ehealth.platform.pharmacy.stock.PharmacyReceiptLine;
import co.ehealth.platform.pharmacy.stock.PharmacyReceiptLineRepository;
import co.ehealth.platform.pharmacy.stock.PharmacyReceiptRepository;
import co.ehealth.platform.pharmacy.purchasing.PurchaseOrderApprovers.DecisionRight;
import co.ehealth.platform.pharmacy.purchasing.PurchaseOrderProducts.ProductFacts;
import co.ehealth.platform.pharmacy.supplier.PharmacySupplier;
import co.ehealth.platform.pharmacy.supplier.SupplierService;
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

// One purchase order as its page shows it: header, lines with the clinic's
// stock levels and what has arrived, the deliveries (GRNs) against it,
// history, who can approve, and what the viewer may do next.
@Component
public class PurchaseOrderDetailQuery {

    private final PurchaseOrderRepository orderRepository;
    private final PurchaseOrderEventRepository eventRepository;
    private final PurchaseOrderProducts products;
    private final PurchaseOrderApprovers approvers;
    private final FacilityAccess facilityAccess;
    private final FacilityRepository facilityRepository;
    private final SupplierService supplierService;
    private final CostCentreRepository costCentreRepository;
    private final CostCentreService costCentreService;
    private final PharmacyPeople people;
    private final PharmacyReceiptRepository receiptRepository;
    private final PharmacyReceiptLineRepository receiptLineRepository;
    private final Clock clock;

    public PurchaseOrderDetailQuery(PurchaseOrderRepository orderRepository, PurchaseOrderEventRepository eventRepository,
                                    PurchaseOrderProducts products, PurchaseOrderApprovers approvers,
                                    FacilityAccess facilityAccess, FacilityRepository facilityRepository,
                                    SupplierService supplierService, CostCentreRepository costCentreRepository,
                                    CostCentreService costCentreService, PharmacyPeople people,
                                    PharmacyReceiptRepository receiptRepository,
                                    PharmacyReceiptLineRepository receiptLineRepository, Clock clock) {
        this.orderRepository = orderRepository;
        this.eventRepository = eventRepository;
        this.products = products;
        this.approvers = approvers;
        this.facilityAccess = facilityAccess;
        this.facilityRepository = facilityRepository;
        this.supplierService = supplierService;
        this.costCentreRepository = costCentreRepository;
        this.costCentreService = costCentreService;
        this.people = people;
        this.receiptRepository = receiptRepository;
        this.receiptLineRepository = receiptLineRepository;
        this.clock = clock;
    }

    public record Supplier(UUID id, String name, String code, String email, String contactName) {
    }

    public record Account(UUID id, String accountNumber, String name) {
    }

    public record Stock(long onHand, long onOrder, Integer minimum, Integer maximum, Integer suggestedPacks) {
    }

    public record Line(UUID id, int lineNo, UUID productId, String productName, String productCode, int unitsPerPack,
                       int packs, Integer approvedPacks, int units, BigDecimal packCost, BigDecimal value,
                       String aboveMaxReason, int receivedUnits, int receivedPacks, int owedPacks, Stock stock) {
    }

    public record Event(Instant occurredAt, PurchaseOrderEvent.Kind kind, String actorName, String detail) {
    }

    public record Actions(boolean canEdit, boolean canSubmit, boolean canCancel, boolean canDecide,
                          String decisionBlockedReason, boolean canPost, boolean canReceive, boolean canCloseShort) {
    }

    /** One GRN against the order: the packs it put on the shelf, valued at the order's pack costs. */
    public record Delivery(UUID id, String number, Instant receivedAt, String receivedByName, String invoiceNumber,
                           int packs, BigDecimal value, boolean reversed) {
    }

    public record Detail(UUID id, String number, PurchaseOrderStatus status, DeliveryStatus deliveryStatus,
                         UUID facilityId, String clinic, Supplier supplier, OrderType orderType, Account account,
                         boolean accountRequired, String voucherNumber, LocalDate expectedDelivery, BigDecimal charges,
                         String notes, BigDecimal linesValue, BigDecimal total, UUID createdBy, String createdByName,
                         Instant createdAt, Instant submittedAt, String approvedByName, Instant approvedAt,
                         String postedByName, Instant postedAt, String supplierEmailedTo, String declinedByName,
                         Instant declinedAt, String declineReason, String cancelledByName, Instant cancelledAt,
                         String cancelReason, long version, List<Line> lines, List<Event> history,
                         List<String> approvers, Actions actions, String closedShortByName, Instant closedShortAt,
                         String closeShortReason, List<Delivery> deliveries) {
    }

    @Transactional(readOnly = true)
    public Detail detail(UUID id, UUID viewerId, boolean canManage) {
        PurchaseOrder order = orderRepository.findById(id).orElseThrow(PurchaseOrderNotFoundException::new);
        facilityAccess.require(viewerId, order.getFacilityId());
        PharmacySupplier supplier = supplierService.get(order.getSupplierId());
        Map<UUID, ProductFacts> facts = products.facts(order.getFacilityId(),
                order.getLines().stream().map(PurchaseOrderLine::getProductId).toList(), order.getId());
        boolean posted = order.getStatus() == PurchaseOrderStatus.POSTED;
        List<Line> lines = order.getLines().stream().map(line -> line(line, facts.get(line.getProductId()), posted)).toList();
        List<Event> history = eventRepository.findByPurchaseOrderIdOrderByOccurredAtAsc(order.getId()).stream()
                .map(e -> new Event(e.getOccurredAt(), e.getKind(), e.getActorName(), e.getDetail())).toList();
        Account account = order.getCostCentreId() == null ? null : costCentreRepository.findById(order.getCostCentreId())
                .map(c -> new Account(c.getId(), c.details().accountNumber(), c.details().name())).orElse(null);
        return new Detail(order.getId(), order.getNumber(), order.getStatus(), order.getDeliveryStatus(),
                order.getFacilityId(), facilityRepository.findById(order.getFacilityId()).map(Facility::getName).orElse(null),
                new Supplier(supplier.getId(), supplier.getName(), supplier.getCode(), supplier.getEmail(),
                        supplier.getContactName()),
                order.getOrderType(), account, costCentreService.requiresCostCentre(order.getFacilityId()),
                order.getVoucherNumber(), order.getExpectedDelivery(), order.getCharges(), order.getNotes(),
                order.linesValue(), order.total(), order.getCreatedBy(), order.getCreatedByName(), order.getCreatedAt(),
                order.getSubmittedAt(), order.getApprovedByName(), order.getApprovedAt(), order.getPostedByName(),
                order.getPostedAt(), order.getSupplierEmailedTo(), order.getDeclinedByName(), order.getDeclinedAt(),
                order.getDeclineReason(), order.getCancelledByName(), order.getCancelledAt(), order.getCancelReason(),
                order.getVersion(), lines, history, approvers(order), actions(order, viewerId, canManage),
                order.getClosedShortByName(), order.getClosedShortAt(), order.getCloseShortReason(), deliveries(order));
    }

    private List<Delivery> deliveries(PurchaseOrder order) {
        List<PharmacyReceipt> receipts = receiptRepository.findByPurchaseOrderIdOrderByCreatedAtAsc(order.getId());
        if (receipts.isEmpty()) {
            return List.of();
        }
        Map<UUID, PurchaseOrderLine> orderLines = order.getLines().stream()
                .collect(Collectors.toMap(PurchaseOrderLine::getId, Function.identity()));
        Map<UUID, List<PharmacyReceiptLine>> linesByReceipt = receiptLineRepository
                .findByReceiptIdIn(receipts.stream().map(PharmacyReceipt::getId).toList()).stream()
                .collect(Collectors.groupingBy(PharmacyReceiptLine::getReceiptId));
        return receipts.stream().map(receipt -> {
            int packs = 0;
            BigDecimal value = BigDecimal.ZERO;
            for (PharmacyReceiptLine line : linesByReceipt.getOrDefault(receipt.getId(), List.of())) {
                PurchaseOrderLine orderLine = orderLines.get(line.getPurchaseOrderLineId());
                if (orderLine == null) {
                    continue;
                }
                int linePacks = line.getBaseQuantity() / orderLine.getPackSize();
                packs += linePacks;
                value = value.add(orderLine.getPackCost().multiply(BigDecimal.valueOf(linePacks)));
            }
            return new Delivery(receipt.getId(), receipt.getReceiptNumber(), receipt.getCreatedAt(),
                    receipt.getCreatedByName(), receipt.getInvoiceNumber(), packs, value, receipt.isReversed());
        }).toList();
    }

    private static Line line(PurchaseOrderLine line, ProductFacts product, boolean posted) {
        Stock stock = product == null ? null : new Stock(product.levels().onHand(), product.levels().onOrder(),
                product.levels().minimum(), product.levels().maximum(),
                PurchaseOrderRules.suggestedPacks(product.levels(), line.getPackSize()));
        return new Line(line.getId(), line.getLineNo(), line.getProductId(),
                product == null ? "Unknown product" : product.name(), product == null ? null : product.code(),
                line.getPackSize(), line.getPacks(), line.getApprovedPacks(), line.effectiveUnits(), line.getPackCost(),
                line.value(), line.getAboveMaxReason(), line.getReceivedUnits(), line.receivedPacks(),
                posted ? line.outstandingPacks() : 0, stock);
    }

    private List<String> approvers(PurchaseOrder order) {
        if (order.getStatus() != PurchaseOrderStatus.PENDING_APPROVAL) {
            return List.of();
        }
        return people.registeredPharmacists(order.getFacilityId(), LocalDate.now(clock)).stream()
                .filter(p -> !p.userId().equals(order.getCreatedBy())).map(Recipient::fullName).toList();
    }

    // The same rules the services enforce: only the person who raised a draft
    // changes or sends it; they, or anyone who could approve it, may cancel.
    private Actions actions(PurchaseOrder order, UUID viewerId, boolean canManage) {
        PurchaseOrderStatus status = order.getStatus();
        boolean draft = status == PurchaseOrderStatus.DRAFT;
        boolean pending = status == PurchaseOrderStatus.PENDING_APPROVAL;
        boolean raisedIt = order.getCreatedBy().equals(viewerId);
        DecisionRight right = draft || pending ? approvers.decisionRight(order, viewerId) : new DecisionRight(false, null);
        boolean owed = status == PurchaseOrderStatus.POSTED && (order.getDeliveryStatus() == DeliveryStatus.AWAITING
                || order.getDeliveryStatus() == DeliveryStatus.PART_RECEIVED);
        boolean clinicOpen = facilityRepository.findById(order.getFacilityId()).map(Facility::isActive).orElse(false);
        return new Actions(canManage && draft && raisedIt, canManage && draft && raisedIt,
                canManage && (draft || pending) && (raisedIt || right.allowed()),
                canManage && pending && right.allowed(), pending ? right.reason() : null,
                canManage && status == PurchaseOrderStatus.APPROVED, canManage && owed && clinicOpen, canManage && owed);
    }
}
