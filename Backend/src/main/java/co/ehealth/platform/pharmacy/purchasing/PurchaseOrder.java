package co.ehealth.platform.pharmacy.purchasing;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

// An order to a supplier for one clinic's store. Draft -> Pending approval ->
// Approved -> Posted, or Declined (by the approver) or Cancelled (before a
// decision). Every change of status goes through a method here that refuses a
// change the current status doesn't allow, however the request arrives.
@Entity
@Table(name = "pharmacy_purchase_orders")
public class PurchaseOrder {

    @Id
    @GeneratedValue
    private UUID id;

    @Column(name = "po_number", nullable = false, updatable = false, length = 20)
    private String number;

    @Column(name = "facility_id", nullable = false, updatable = false)
    private UUID facilityId;

    @Column(name = "supplier_id", nullable = false)
    private UUID supplierId;

    @Column(name = "request_id", updatable = false)
    private UUID requestId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private PurchaseOrderStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "delivery_status", nullable = false, length = 20)
    private DeliveryStatus deliveryStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "order_type", length = 20)
    private OrderType orderType;

    @Column(name = "cost_centre_id")
    private UUID costCentreId;

    @Column(name = "voucher_number", length = 40)
    private String voucherNumber;

    @Column(name = "expected_delivery")
    private LocalDate expectedDelivery;

    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal charges;

    @Column(length = 1000)
    private String notes;

    @Column(name = "created_by", nullable = false, updatable = false)
    private UUID createdBy;

    @Column(name = "created_by_name", nullable = false, updatable = false, length = 200)
    private String createdByName;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "submitted_at")
    private Instant submittedAt;

    @Column(name = "approved_by")
    private UUID approvedBy;

    @Column(name = "approved_by_name", length = 200)
    private String approvedByName;

    @Column(name = "approved_at")
    private Instant approvedAt;

    @Column(name = "posted_by")
    private UUID postedBy;

    @Column(name = "posted_by_name", length = 200)
    private String postedByName;

    @Column(name = "posted_at")
    private Instant postedAt;

    @Column(name = "supplier_emailed_to", length = 200)
    private String supplierEmailedTo;

    @Column(name = "declined_by")
    private UUID declinedBy;

    @Column(name = "declined_by_name", length = 200)
    private String declinedByName;

    @Column(name = "declined_at")
    private Instant declinedAt;

    @Column(name = "decline_reason", length = 500)
    private String declineReason;

    @Column(name = "cancelled_by")
    private UUID cancelledBy;

    @Column(name = "cancelled_by_name", length = 200)
    private String cancelledByName;

    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    @Column(name = "cancel_reason", length = 500)
    private String cancelReason;

    @Column(name = "closed_short_by")
    private UUID closedShortBy;

    @Column(name = "closed_short_by_name", length = 200)
    private String closedShortByName;

    @Column(name = "closed_short_at")
    private Instant closedShortAt;

    @Column(name = "close_short_reason", length = 500)
    private String closeShortReason;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private long version;

    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("lineNo")
    private List<PurchaseOrderLine> lines = new ArrayList<>();

    protected PurchaseOrder() {
    }

    public PurchaseOrder(String number, UUID facilityId, UUID supplierId, UUID requestId, Header header,
                         List<LineInput> lines, Person creator, Instant now) {
        this.number = number;
        this.facilityId = facilityId;
        this.requestId = requestId;
        this.createdBy = creator.id();
        this.createdByName = creator.name();
        this.createdAt = now;
        this.status = PurchaseOrderStatus.DRAFT;
        this.deliveryStatus = DeliveryStatus.NOT_DUE;
        this.updatedAt = now;
        write(supplierId, header, lines);
    }

    /** What the person ordering fills in. Voucher and account may wait until later. */
    public record Header(OrderType orderType, UUID costCentreId, String voucherNumber, LocalDate expectedDelivery,
                         BigDecimal charges, String notes) {
    }

    /** A line as ordered, priced and sized from the catalogue by the service. */
    public record LineInput(UUID productId, int packs, int unitsPerPack, BigDecimal packCost, String aboveMaxReason) {
    }

    public record Person(UUID id, String name) {
    }

    /** Returns whether anything changed; a save with nothing new leaves the order untouched. */
    public boolean editDraft(UUID newSupplierId, Header header, List<LineInput> newLines, Instant now) {
        require(status == PurchaseOrderStatus.DRAFT, "Only a draft can be edited.");
        String before = contentSnapshot();
        write(newSupplierId, header, newLines);
        boolean changed = !before.equals(contentSnapshot());
        if (changed) {
            updatedAt = now;
        }
        return changed;
    }

    /** Sends the draft for approval. The account rule is the clinic's, so the caller says whether it applies. */
    public void submit(boolean accountRequired, Instant now) {
        require(status == PurchaseOrderStatus.DRAFT, "Only a draft can be sent for approval.");
        require(orderType != null, "Choose the order type before sending the order for approval.");
        require(!accountRequired || costCentreId != null,
                "This clinic charges orders to an account. Choose the account before sending it for approval.");
        status = PurchaseOrderStatus.PENDING_APPROVAL;
        submittedAt = now;
        updatedAt = now;
    }

    public void cancel(String reason, Person actor, Instant now) {
        require(status == PurchaseOrderStatus.DRAFT || status == PurchaseOrderStatus.PENDING_APPROVAL,
                "Only a draft or an order waiting for approval can be cancelled.");
        status = PurchaseOrderStatus.CANCELLED;
        cancelledBy = actor.id();
        cancelledByName = actor.name();
        cancelledAt = now;
        cancelReason = reason;
        updatedAt = now;
    }

    /**
     * Every line gets an approved pack count between 0 and what was ordered; at
     * least one must be more than 0. The voucher is required from here on.
     */
    public void approve(Map<UUID, Integer> approvedPacksByLine, String voucher, Person approver, Instant now) {
        require(status == PurchaseOrderStatus.PENDING_APPROVAL, "This order is not waiting for approval.");
        require(voucher != null, "Enter the voucher number to approve the order.");
        for (PurchaseOrderLine line : lines) {
            Integer packs = approvedPacksByLine.get(line.getId());
            require(packs != null, "Give an approved number of packs for every line.");
            require(packs >= 0 && packs <= line.getPacks(), "You can't approve more packs than were ordered.");
            line.approve(packs);
        }
        require(lines.stream().anyMatch(line -> line.effectivePacks() > 0),
                "Approve at least one line, or decline the order.");
        voucherNumber = voucher;
        status = PurchaseOrderStatus.APPROVED;
        approvedBy = approver.id();
        approvedByName = approver.name();
        approvedAt = now;
        updatedAt = now;
    }

    public void decline(String reason, Person approver, Instant now) {
        require(status == PurchaseOrderStatus.PENDING_APPROVAL, "This order is not waiting for approval.");
        status = PurchaseOrderStatus.DECLINED;
        declinedBy = approver.id();
        declinedByName = approver.name();
        declinedAt = now;
        declineReason = reason;
        updatedAt = now;
    }

    /** Sends the approved order to the supplier; deliveries are now due. */
    public void post(Person actor, String emailedTo, Instant now) {
        require(status == PurchaseOrderStatus.APPROVED, "Only an approved order can be posted.");
        status = PurchaseOrderStatus.POSTED;
        deliveryStatus = DeliveryStatus.AWAITING;
        postedBy = actor.id();
        postedByName = actor.name();
        postedAt = now;
        supplierEmailedTo = emailedTo;
        updatedAt = now;
    }

    /** Receiving needs a posted order the supplier still owes something on. */
    public void requireReceivable() {
        require(status == PurchaseOrderStatus.POSTED, "Only a posted order can be received.");
        require(deliveryStatus != DeliveryStatus.RECEIVED, "This order has been received in full.");
        require(deliveryStatus != DeliveryStatus.CLOSED_SHORT,
                "This order was closed short, so nothing more can be received against it.");
    }

    /**
     * Records what a GRN brought in, in units per line. Never more than a line
     * still owes; the delivery status follows.
     */
    public void receive(Map<UUID, Integer> unitsByLine, Instant now) {
        requireReceivable();
        unitsByLine.forEach((lineId, units) -> {
            PurchaseOrderLine line = findLine(lineId)
                    .orElseThrow(() -> new InvalidPurchaseOrderException("That line isn't on this order."));
            require(units > 0 && units <= line.outstandingPacks() * line.getPackSize(),
                    "You can't receive more than is still owed on a line.");
            line.receive(units);
        });
        refreshDeliveryStatus();
        updatedAt = now;
    }

    /** A GRN was reversed: its units are owed again. An order closed short stays closed. */
    public void unreceive(Map<UUID, Integer> unitsByLine, Instant now) {
        unitsByLine.forEach((lineId, units) -> findLine(lineId).ifPresent(line -> line.unreceive(units)));
        if (deliveryStatus != DeliveryStatus.CLOSED_SHORT) {
            refreshDeliveryStatus();
        }
        updatedAt = now;
    }

    /** The supplier won't deliver the rest: the order stops counting as on order. */
    public void closeShort(String reason, Person actor, Instant now) {
        require(status == PurchaseOrderStatus.POSTED
                        && (deliveryStatus == DeliveryStatus.AWAITING || deliveryStatus == DeliveryStatus.PART_RECEIVED),
                "Only a posted order still waiting for stock can be closed short.");
        require(reason != null, "Give a reason for closing the order short.");
        deliveryStatus = DeliveryStatus.CLOSED_SHORT;
        closedShortBy = actor.id();
        closedShortByName = actor.name();
        closedShortAt = now;
        closeShortReason = reason;
        updatedAt = now;
    }

    // Received when every approved line has arrived in full; part received
    // once anything has; otherwise still awaited.
    private void refreshDeliveryStatus() {
        boolean allIn = lines.stream().filter(line -> line.effectivePacks() > 0)
                .allMatch(PurchaseOrderLine::isFullyReceived);
        boolean anyIn = lines.stream().anyMatch(line -> line.getReceivedUnits() > 0);
        deliveryStatus = allIn ? DeliveryStatus.RECEIVED : anyIn ? DeliveryStatus.PART_RECEIVED : DeliveryStatus.AWAITING;
    }

    /** Lines at their approved packs once decided, as ordered before. */
    public BigDecimal linesValue() {
        return lines.stream().map(PurchaseOrderLine::value).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** What the order costs: its lines plus delivery and other charges. One figure everywhere. */
    public BigDecimal total() {
        return linesValue().add(charges);
    }

    public Optional<PurchaseOrderLine> findLine(UUID lineId) {
        return lines.stream().filter(line -> line.getId().equals(lineId)).findFirst();
    }

    private void write(UUID newSupplierId, Header header, List<LineInput> newLines) {
        require(!newLines.isEmpty(), "Add at least one product to the order.");
        this.supplierId = newSupplierId;
        this.orderType = header.orderType();
        this.costCentreId = header.costCentreId();
        this.voucherNumber = header.voucherNumber();
        this.expectedDelivery = header.expectedDelivery();
        this.charges = header.charges();
        this.notes = header.notes();
        replaceLines(newLines);
    }

    // Everything a draft save can change, in a form that compares money by
    // value (25.5 and 25.50 are the same charge).
    private String contentSnapshot() {
        StringBuilder snapshot = new StringBuilder().append(supplierId).append('|').append(orderType).append('|')
                .append(costCentreId).append('|').append(voucherNumber).append('|').append(expectedDelivery).append('|')
                .append(charges == null ? null : charges.stripTrailingZeros().toPlainString()).append('|').append(notes);
        for (PurchaseOrderLine line : lines) {
            snapshot.append('|').append(line.getLineNo()).append(':').append(line.getProductId()).append(':')
                    .append(line.getPacks()).append(':').append(line.getPackSize()).append(':')
                    .append(line.getPackCost().stripTrailingZeros().toPlainString()).append(':')
                    .append(line.getAboveMaxReason());
        }
        return snapshot.toString();
    }

    // Lines are matched by product and updated in place, not deleted and
    // re-added: Hibernate inserts before it deletes, which would trip the
    // one-line-per-product key when a product stays on the order.
    private void replaceLines(List<LineInput> newLines) {
        Map<UUID, PurchaseOrderLine> existing = lines.stream()
                .collect(Collectors.toMap(PurchaseOrderLine::getProductId, Function.identity()));
        List<PurchaseOrderLine> next = new ArrayList<>();
        int lineNo = 1;
        for (LineInput input : newLines) {
            PurchaseOrderLine line = existing.get(input.productId());
            if (line == null) {
                line = new PurchaseOrderLine(this, lineNo, input);
            } else {
                line.rewrite(lineNo, input);
            }
            next.add(line);
            lineNo++;
        }
        // Touch the collection only when something moved: a changed collection
        // counts as a change to the order and bumps its version.
        lines.retainAll(next);
        next.stream().filter(line -> !lines.contains(line)).forEach(lines::add);
        Comparator<PurchaseOrderLine> byLineNo = Comparator.comparingInt(PurchaseOrderLine::getLineNo);
        if (!inOrder(lines, byLineNo)) {
            lines.sort(byLineNo);
        }
    }

    private static <T> boolean inOrder(List<T> items, Comparator<T> order) {
        for (int i = 1; i < items.size(); i++) {
            if (order.compare(items.get(i - 1), items.get(i)) > 0) {
                return false;
            }
        }
        return true;
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new InvalidPurchaseOrderException(message);
        }
    }

    public UUID getId() {
        return id;
    }

    public String getNumber() {
        return number;
    }

    public UUID getFacilityId() {
        return facilityId;
    }

    public UUID getSupplierId() {
        return supplierId;
    }

    public UUID getRequestId() {
        return requestId;
    }

    public PurchaseOrderStatus getStatus() {
        return status;
    }

    public DeliveryStatus getDeliveryStatus() {
        return deliveryStatus;
    }

    public OrderType getOrderType() {
        return orderType;
    }

    public UUID getCostCentreId() {
        return costCentreId;
    }

    public String getVoucherNumber() {
        return voucherNumber;
    }

    public LocalDate getExpectedDelivery() {
        return expectedDelivery;
    }

    public BigDecimal getCharges() {
        return charges;
    }

    public String getNotes() {
        return notes;
    }

    public UUID getCreatedBy() {
        return createdBy;
    }

    public String getCreatedByName() {
        return createdByName;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getSubmittedAt() {
        return submittedAt;
    }

    public String getApprovedByName() {
        return approvedByName;
    }

    public Instant getApprovedAt() {
        return approvedAt;
    }

    public String getPostedByName() {
        return postedByName;
    }

    public Instant getPostedAt() {
        return postedAt;
    }

    public String getSupplierEmailedTo() {
        return supplierEmailedTo;
    }

    public String getDeclinedByName() {
        return declinedByName;
    }

    public Instant getDeclinedAt() {
        return declinedAt;
    }

    public String getDeclineReason() {
        return declineReason;
    }

    public UUID getCancelledBy() {
        return cancelledBy;
    }

    public String getCancelledByName() {
        return cancelledByName;
    }

    public Instant getCancelledAt() {
        return cancelledAt;
    }

    public String getCancelReason() {
        return cancelReason;
    }

    public String getClosedShortByName() {
        return closedShortByName;
    }

    public Instant getClosedShortAt() {
        return closedShortAt;
    }

    public String getCloseShortReason() {
        return closeShortReason;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public long getVersion() {
        return version;
    }

    public List<PurchaseOrderLine> getLines() {
        return Collections.unmodifiableList(lines);
    }
}
