package co.ehealth.platform.pharmacy.requisition;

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
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

// A demander's request for stock from its clinic's store. Every change of
// status goes through a method here, which refuses a change the current
// status does not allow, so the rules hold however a request arrives.
@Entity
@Table(name = "pharmacy_requisitions")
public class Requisition {

    @Id
    @GeneratedValue
    private UUID id;

    @Column(nullable = false, length = 20, updatable = false)
    private String number;

    @Column(name = "facility_id", nullable = false, updatable = false)
    private UUID facilityId;

    @Column(name = "demander_id", nullable = false, updatable = false)
    private UUID demanderId;

    @Column(name = "store_location_id", nullable = false)
    private UUID storeLocationId;

    @Column(name = "cost_centre_id")
    private UUID costCentreId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private RequisitionPriority priority;

    @Column(name = "required_by", nullable = false)
    private LocalDate requiredBy;

    @Column(name = "off_schedule_reason", length = 500)
    private String offScheduleReason;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private RequisitionStatus status;

    @Column(name = "requested_by", nullable = false, updatable = false)
    private UUID requestedBy;

    @Column(name = "requested_by_name", nullable = false, updatable = false, length = 200)
    private String requestedByName;

    @Column(name = "submitted_at")
    private Instant submittedAt;

    @Column(name = "decided_by")
    private UUID decidedBy;

    @Column(name = "decided_by_name", length = 200)
    private String decidedByName;

    @Column(name = "decided_at")
    private Instant decidedAt;

    @Column(name = "decline_reason", length = 500)
    private String declineReason;

    @Column(name = "closed_by")
    private UUID closedBy;

    @Column(name = "closed_by_name", length = 200)
    private String closedByName;

    @Column(name = "closed_at")
    private Instant closedAt;

    @Column(name = "close_reason", length = 500)
    private String closeReason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private long version;

    @OneToMany(mappedBy = "requisition", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("lineNo")
    private List<RequisitionLine> lines = new ArrayList<>();

    protected Requisition() {
    }

    public Requisition(String number, UUID facilityId, UUID demanderId, Placement placement, Header header,
                       Person requester, Instant now) {
        this.number = number;
        this.facilityId = facilityId;
        this.demanderId = demanderId;
        this.requestedBy = requester.id();
        this.requestedByName = requester.name();
        this.status = RequisitionStatus.DRAFT;
        this.createdAt = now;
        place(placement);
        applyHeader(header, now);
    }

    /** What the requester fills in. */
    public record Header(RequisitionPriority priority, LocalDate requiredBy, String offScheduleReason) {
    }

    /** Where the stock comes from and what it is charged to, taken from the demander. */
    public record Placement(UUID storeLocationId, UUID costCentreId) {
    }

    public record Person(UUID id, String name) {
    }

    /** A line as the requester entered it, with the unit cost it is valued at. */
    public record PricedLine(UUID productId, int quantity, BigDecimal unitCost, String reason) {
    }

    public record Approval(int quantity, String note) {
    }

    public void editDraft(Header header, Placement placement, List<PricedLine> newLines, Instant now) {
        require(status == RequisitionStatus.DRAFT, "Only a draft can be edited.");
        place(placement);
        applyHeader(header, now);
        replaceLines(newLines);
    }

    public void submit(Header header, Placement placement, List<PricedLine> newLines, Instant now) {
        editDraft(header, placement, newLines, now);
        require(!lines.isEmpty(), "Add at least one product before submitting.");
        status = RequisitionStatus.SUBMITTED;
        submittedAt = now;
    }

    public void cancel(Instant now) {
        require(status == RequisitionStatus.DRAFT || status == RequisitionStatus.SUBMITTED,
                "Only a draft or a requisition still waiting for approval can be cancelled.");
        status = RequisitionStatus.CANCELLED;
        updatedAt = now;
    }

    /** Every line gets a decision; a line approved at 0 stays on record with its note. */
    public void approve(Map<UUID, Approval> approvals, Person approver, Instant now) {
        requireAwaitingDecision();
        for (RequisitionLine line : lines) {
            Approval approval = approvals.get(line.getId());
            require(approval != null, "Give an approved quantity for every line.");
            require(approval.quantity() >= 0 && approval.quantity() <= line.getRequestedQuantity(),
                    "An approved quantity can't be more than was asked for.");
            line.approve(approval.quantity(), approval.note());
        }
        require(lines.stream().anyMatch(line -> line.getApprovedQuantity() > 0),
                "Approve at least one line, or decline the requisition.");
        decided(approver, now);
        status = RequisitionStatus.APPROVED;
    }

    public void decline(String reason, Person approver, Instant now) {
        requireAwaitingDecision();
        decided(approver, now);
        declineReason = reason;
        status = RequisitionStatus.DECLINED;
    }

    /** Records what one issue note took from the store, line by line. */
    public void recordIssue(Map<UUID, Integer> issuedByLine, Instant now) {
        requireAwaitingIssue();
        issuedByLine.forEach((lineId, quantity) -> {
            RequisitionLine line = line(lineId);
            require(quantity > 0 && quantity <= line.outstanding(),
                    "You can't issue more than is still owed on a line.");
            line.recordIssued(quantity);
        });
        status = hasOutstanding() ? RequisitionStatus.PART_ISSUED : RequisitionStatus.ISSUED;
        updatedAt = now;
    }

    /** Nothing more will be issued; what is still owed is closed with a reason. */
    public void closeRemaining(String reason, Person actor, Instant now) {
        requireAwaitingIssue();
        require(hasOutstanding(), "Nothing is still owed on this requisition.");
        lines.forEach(RequisitionLine::closeRest);
        closedBy = actor.id();
        closedByName = actor.name();
        closedAt = now;
        closeReason = reason;
        status = RequisitionStatus.ISSUED;
        updatedAt = now;
    }

    public boolean hasOutstanding() {
        return lines.stream().anyMatch(line -> line.outstanding() > 0);
    }

    public BigDecimal value() {
        return lines.stream().map(RequisitionLine::value).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public BigDecimal requestedValue() {
        return lines.stream().map(RequisitionLine::requestedValue).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public RequisitionLine line(UUID lineId) {
        return findLine(lineId).orElseThrow(() -> new InvalidRequisitionException("That line is not on this requisition."));
    }

    public Optional<RequisitionLine> findLine(UUID lineId) {
        return lines.stream().filter(line -> line.getId().equals(lineId)).findFirst();
    }

    // Lines are matched by product and updated in place, not deleted and
    // re-added: Hibernate inserts before it deletes, which would trip the
    // one-line-per-product key when a product stays on the requisition.
    private void replaceLines(List<PricedLine> newLines) {
        Map<UUID, RequisitionLine> existing = lines.stream()
                .collect(Collectors.toMap(RequisitionLine::getProductId, Function.identity()));
        List<RequisitionLine> next = new ArrayList<>();
        int lineNo = 1;
        for (PricedLine input : newLines) {
            RequisitionLine line = existing.get(input.productId());
            if (line == null) {
                line = new RequisitionLine(this, lineNo, input.productId(), input.quantity(), input.unitCost(),
                        input.reason());
            } else {
                line.rewrite(lineNo, input.quantity(), input.unitCost(), input.reason());
            }
            next.add(line);
            lineNo++;
        }
        lines.retainAll(next);
        next.stream().filter(line -> !lines.contains(line)).forEach(lines::add);
        lines.sort((a, b) -> Integer.compare(a.getLineNo(), b.getLineNo()));
    }

    private void place(Placement placement) {
        this.storeLocationId = placement.storeLocationId();
        this.costCentreId = placement.costCentreId();
    }

    private void applyHeader(Header header, Instant now) {
        this.priority = header.priority();
        this.requiredBy = header.requiredBy();
        this.offScheduleReason = header.offScheduleReason();
        this.updatedAt = now;
    }

    private void decided(Person approver, Instant now) {
        decidedBy = approver.id();
        decidedByName = approver.name();
        decidedAt = now;
        updatedAt = now;
    }

    private void requireAwaitingDecision() {
        require(status == RequisitionStatus.SUBMITTED, "This requisition is not waiting for approval.");
    }

    private void requireAwaitingIssue() {
        require(status.awaitsIssue(), "This requisition is not waiting to be issued.");
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new InvalidRequisitionException(message);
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

    public UUID getDemanderId() {
        return demanderId;
    }

    public UUID getStoreLocationId() {
        return storeLocationId;
    }

    public UUID getCostCentreId() {
        return costCentreId;
    }

    public RequisitionPriority getPriority() {
        return priority;
    }

    public LocalDate getRequiredBy() {
        return requiredBy;
    }

    public String getOffScheduleReason() {
        return offScheduleReason;
    }

    public RequisitionStatus getStatus() {
        return status;
    }

    public UUID getRequestedBy() {
        return requestedBy;
    }

    public String getRequestedByName() {
        return requestedByName;
    }

    public Instant getSubmittedAt() {
        return submittedAt;
    }

    public UUID getDecidedBy() {
        return decidedBy;
    }

    public String getDecidedByName() {
        return decidedByName;
    }

    public Instant getDecidedAt() {
        return decidedAt;
    }

    public String getDeclineReason() {
        return declineReason;
    }

    public String getClosedByName() {
        return closedByName;
    }

    public Instant getClosedAt() {
        return closedAt;
    }

    public String getCloseReason() {
        return closeReason;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public long getVersion() {
        return version;
    }

    public List<RequisitionLine> getLines() {
        return Collections.unmodifiableList(lines);
    }
}
