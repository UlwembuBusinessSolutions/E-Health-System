package co.ehealth.platform.pharmacy.purchasing;

import co.ehealth.platform.core.audit.AuditDetails;
import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.facility.Facility;
import co.ehealth.platform.facility.FacilityAccess;
import co.ehealth.platform.facility.FacilityNotFoundException;
import co.ehealth.platform.facility.FacilityRepository;
import co.ehealth.platform.pharmacy.PharmacyPeople;
import co.ehealth.platform.pharmacy.Rands;
import co.ehealth.platform.pharmacy.purchasing.PurchaseOrder.Person;
import co.ehealth.platform.pharmacy.stock.ExpiryPrecision;
import co.ehealth.platform.pharmacy.stock.PharmacyProduct;
import co.ehealth.platform.pharmacy.stock.PharmacyProductRepository;
import co.ehealth.platform.pharmacy.stock.PharmacyReceipt;
import co.ehealth.platform.pharmacy.stock.PharmacyReceiptLine;
import co.ehealth.platform.pharmacy.stock.PharmacyReceiptLineRepository;
import co.ehealth.platform.pharmacy.stock.PharmacyReceiptRepository;
import co.ehealth.platform.pharmacy.stock.PharmacyReceiptService;
import co.ehealth.platform.pharmacy.stock.PharmacyReceiptService.LineFlag;
import co.ehealth.platform.pharmacy.stock.PharmacyReceiptService.OrderLineLink;
import co.ehealth.platform.pharmacy.stock.PharmacyReceiptService.OrderLink;
import co.ehealth.platform.pharmacy.stock.PharmacyReceiptService.ReceiveLineCommand;
import co.ehealth.platform.pharmacy.stock.PharmacyReceiptService.ReceiveStockCommand;
import co.ehealth.platform.pharmacy.stock.PharmacyStockTransactionRepository;
import co.ehealth.platform.pharmacy.stock.PharmacyValidationException;
import co.ehealth.platform.pharmacy.stock.ReceiptFlagReason;
import co.ehealth.platform.pharmacy.stock.ReceiptReversedEvent;
import co.ehealth.platform.pharmacy.stock.StaleRecordException;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

// Receiving a delivery against a posted purchase order: a GRN. The GRN is an
// ordinary stock receipt (PharmacyReceiptService) linked to the order, so the
// stock goes on the shelf by batch and expiry in the same step, with every
// receipt rule (expired batches, cold chain, serials, rejected units) applied.
// Unlike Tshwane there is no "received but not posted" GRN, and a line can't
// take more than the supplier still owes: extra stock goes through the
// ordinary Receive screen. Rejected units are recorded, never stocked, and
// stay owed until replaced or the order is closed short.
@Service
public class PurchaseOrderReceivingService {

    static final int MAX_BATCHES_PER_LINE = 20;

    /** One delivery against the order. version is the order's, as the page saw it. */
    public record ReceiveCommand(Long version, String invoiceNumber, String checkedByName, List<LineReceipt> lines) {
    }

    /** What arrived for one order line, in one or more batches. */
    public record LineReceipt(UUID lineId, List<BatchReceipt> batches) {
    }

    /**
     * One batch of a line. packs is what was delivered; rejectedPacks of them
     * are refused (with a reason) and never stocked. A reason with no rejected
     * packs records a problem (a warm cold box, say) while keeping all of it.
     */
    public record BatchReceipt(String lotNumber, LocalDate expiryDate, Integer packs, Integer rejectedPacks,
                               ReceiptFlagReason rejectReason, String rejectNote, BigDecimal temperatureC,
                               Boolean coldBoxIntact, List<String> serialNumbers, BigDecimal invoicePackCost) {
    }

    private final PurchaseOrderRepository orderRepository;
    private final FacilityAccess facilityAccess;
    private final FacilityRepository facilityRepository;
    private final PharmacyReceiptService receiptService;
    private final PharmacyReceiptRepository receiptRepository;
    private final PharmacyReceiptLineRepository receiptLineRepository;
    private final PharmacyStockTransactionRepository transactionRepository;
    private final PharmacyProductRepository productRepository;
    private final PharmacyPeople people;
    private final PurchaseOrderHistory history;
    private final AuditLogService auditLogService;
    private final Clock clock;

    PurchaseOrderReceivingService(PurchaseOrderRepository orderRepository, FacilityAccess facilityAccess,
                                  FacilityRepository facilityRepository, PharmacyReceiptService receiptService,
                                  PharmacyReceiptRepository receiptRepository,
                                  PharmacyReceiptLineRepository receiptLineRepository,
                                  PharmacyStockTransactionRepository transactionRepository,
                                  PharmacyProductRepository productRepository, PharmacyPeople people,
                                  PurchaseOrderHistory history, AuditLogService auditLogService, Clock clock) {
        this.orderRepository = orderRepository;
        this.facilityAccess = facilityAccess;
        this.facilityRepository = facilityRepository;
        this.receiptService = receiptService;
        this.receiptRepository = receiptRepository;
        this.receiptLineRepository = receiptLineRepository;
        this.transactionRepository = transactionRepository;
        this.productRepository = productRepository;
        this.people = people;
        this.history = history;
        this.auditLogService = auditLogService;
        this.clock = clock;
    }

    /**
     * Issues a GRN. The order row is locked first, so two people receiving the
     * same order take turns; a retried submit (same idempotency key) returns the
     * GRN the first attempt made instead of receiving the stock twice.
     */
    @Transactional
    public PharmacyReceipt receive(UUID orderId, ReceiveCommand command, String idempotencyKey, Person actor) {
        PurchaseOrder order = orderRepository.findByIdForUpdate(orderId).orElseThrow(PurchaseOrderNotFoundException::new);
        facilityAccess.require(actor.id(), order.getFacilityId());
        Optional<PharmacyReceipt> earlier = earlierAttempt(idempotencyKey, order);
        if (earlier.isPresent()) {
            return earlier.get();
        }
        StaleRecordException.check(command.version(), order.getVersion(), "purchase order");
        order.requireReceivable();
        Facility clinic = requireOpen(order.getFacilityId());
        LocalDate clinicToday = LocalDate.now(clock.withZone(ZoneId.of(clinic.getTimezone())));
        String invoice = PurchaseOrderRules.text(command.invoiceNumber(), 100, "The invoice or delivery note number");
        if (invoice == null) {
            throw new PharmacyValidationException("Enter the supplier's invoice or delivery note number.");
        }
        String checkedBy = PurchaseOrderRules.text(command.checkedByName(), 200, "Checked by");

        Map<UUID, PurchaseOrderLine> orderLines = order.getLines().stream()
                .collect(Collectors.toMap(PurchaseOrderLine::getId, Function.identity()));
        Map<UUID, PharmacyProduct> products = productRepository.findAllById(order.getLines().stream()
                .map(PurchaseOrderLine::getProductId).toList()).stream()
                .collect(Collectors.toMap(PharmacyProduct::getId, Function.identity()));

        List<ReceiveLineCommand> receiptLines = new ArrayList<>();
        List<OrderLineLink> links = new ArrayList<>();
        Map<UUID, Integer> acceptedUnitsByLine = new LinkedHashMap<>();
        int acceptedPacks = 0;
        int rejectedPacks = 0;
        BigDecimal value = BigDecimal.ZERO;
        Set<UUID> seen = new HashSet<>();
        for (LineReceipt lineReceipt : command.lines() == null ? List.<LineReceipt>of() : command.lines()) {
            if (lineReceipt == null || lineReceipt.lineId() == null || !orderLines.containsKey(lineReceipt.lineId())) {
                throw new PharmacyValidationException("A line on this delivery isn't on the order. Reload the order and try again.");
            }
            if (!seen.add(lineReceipt.lineId())) {
                throw new PharmacyValidationException("Each order line can appear only once on a GRN. Put its batches together.");
            }
            PurchaseOrderLine line = orderLines.get(lineReceipt.lineId());
            PharmacyProduct product = products.get(line.getProductId());
            String name = product == null ? "A product on this order" : product.getDisplayName();
            List<BatchReceipt> batches = lineReceipt.batches() == null ? List.of() : lineReceipt.batches();
            if (batches.isEmpty()) {
                continue;
            }
            if (batches.size() > MAX_BATCHES_PER_LINE) {
                throw new PharmacyValidationException(name + " can have at most " + MAX_BATCHES_PER_LINE + " batches on one GRN.");
            }
            int lineAccepted = 0;
            for (BatchReceipt batch : batches) {
                ReceivingRules.Checked checked = ReceivingRules.check(batch, name, product != null && product.isExpiryTracked(),
                        clinicToday);
                lineAccepted += checked.acceptedPacks();
                rejectedPacks += checked.rejectedPacks();
                receiptLines.add(new ReceiveLineCommand(line.getProductId(), null, checked.lotNumber(), batch.expiryDate(),
                        batch.expiryDate() == null ? null : ExpiryPrecision.DAY, checked.packs(), line.getPackSize(),
                        checked.packs() * line.getPackSize(), batch.serialNumbers(), batch.temperatureC(),
                        batch.coldBoxIntact(), checked.flagged()
                                ? new LineFlag(batch.rejectReason(), checked.note(), checked.acceptedPacks() * line.getPackSize())
                                : null));
                links.add(new OrderLineLink(line.getId(), checked.invoicePackCost()));
            }
            ReceivingRules.requireWithinOwed(name, lineAccepted, line.outstandingPacks());
            if (lineAccepted > 0) {
                acceptedUnitsByLine.put(line.getId(), lineAccepted * line.getPackSize());
                acceptedPacks += lineAccepted;
                value = value.add(line.getPackCost().multiply(BigDecimal.valueOf(lineAccepted)));
            }
        }
        if (receiptLines.isEmpty()) {
            throw new PharmacyValidationException("Enter what arrived for at least one product.");
        }

        PharmacyReceipt receipt = receiptService.receiveForOrder(
                new ReceiveStockCommand(order.getFacilityId(), order.getSupplierId(), invoice, order.getNumber(), null,
                        receiptLines),
                new OrderLink(order.getId(), checkedBy, links),
                idempotencyKey == null || idempotencyKey.isBlank() ? UUID.randomUUID().toString() : idempotencyKey,
                actor.id(), actor.name());

        order.receive(acceptedUnitsByLine, clock.instant());
        orderRepository.save(order);
        String summary = receipt.getReceiptNumber() + " · " + acceptedUnitsByLine.size()
                + (acceptedUnitsByLine.size() == 1 ? " line · " : " lines · ") + acceptedPacks
                + (acceptedPacks == 1 ? " pack" : " packs") + (rejectedPacks > 0 ? " · " + rejectedPacks + " rejected" : "")
                + " · " + Rands.format(value);
        history.record(order.getId(), PurchaseOrderEvent.Kind.RECEIVED, actor.name(), summary);
        auditLogService.append(actor.id(), order.getFacilityId(), "PURCHASE_ORDER_RECEIVED", "PurchaseOrder",
                order.getId().toString(), null, AuditDetails.of("number", order.getNumber(), "grn", receipt.getReceiptNumber(),
                        "acceptedPacks", acceptedPacks, "rejectedPacks", rejectedPacks, "value", Rands.format(value),
                        "deliveryStatus", order.getDeliveryStatus().name()));
        return receipt;
    }

    /** The supplier won't deliver the rest. Needs a reason; the order stops counting as on order. */
    @Transactional
    public PurchaseOrder closeShort(UUID orderId, String reason, Long expectedVersion, Person actor) {
        String cleanReason = PurchaseOrderRules.text(reason, 500, "The reason");
        if (cleanReason == null) {
            throw new PharmacyValidationException("Give a reason for closing the order short, for example the supplier is out of stock.");
        }
        PurchaseOrder order = orderRepository.findByIdForUpdate(orderId).orElseThrow(PurchaseOrderNotFoundException::new);
        facilityAccess.require(actor.id(), order.getFacilityId());
        StaleRecordException.check(expectedVersion, order.getVersion(), "purchase order");
        int owedPacks = order.getLines().stream().mapToInt(PurchaseOrderLine::outstandingPacks).sum();
        order.closeShort(cleanReason, actor, clock.instant());
        orderRepository.save(order);
        history.record(order.getId(), PurchaseOrderEvent.Kind.CLOSED_SHORT, actor.name(),
                owedPacks + (owedPacks == 1 ? " pack" : " packs") + " never delivered · " + cleanReason);
        auditLogService.append(actor.id(), order.getFacilityId(), "PURCHASE_ORDER_CLOSED_SHORT", "PurchaseOrder",
                order.getId().toString(), null, AuditDetails.of("number", order.getNumber(), "owedPacks", owedPacks));
        return order;
    }

    /**
     * A GRN was reversed (its stock left the shelf again): what it brought in
     * is owed on the order again. Runs inside the reversal's transaction, so
     * both happen or neither does.
     */
    @EventListener
    public void onReceiptReversed(ReceiptReversedEvent event) {
        if (event.receiptId() == null) {
            return;
        }
        Optional<PharmacyReceipt> receipt = receiptRepository.findById(event.receiptId())
                .filter(r -> r.getPurchaseOrderId() != null);
        if (receipt.isEmpty()) {
            return;
        }
        PurchaseOrder order = orderRepository.findByIdForUpdate(receipt.get().getPurchaseOrderId())
                .orElseThrow(PurchaseOrderNotFoundException::new);
        Map<UUID, Integer> unitsByLine = receiptLineRepository.findByReceiptId(receipt.get().getId()).stream()
                .filter(line -> line.getPurchaseOrderLineId() != null && line.getBaseQuantity() > 0)
                .collect(Collectors.groupingBy(PharmacyReceiptLine::getPurchaseOrderLineId,
                        Collectors.summingInt(PharmacyReceiptLine::getBaseQuantity)));
        order.unreceive(unitsByLine, clock.instant());
        orderRepository.save(order);
        String actorName = people.person(event.recordedBy()).map(PharmacyPeople.Recipient::fullName).orElse(null);
        history.record(order.getId(), PurchaseOrderEvent.Kind.RECEIPT_REVERSED, actorName,
                receipt.get().getReceiptNumber() + (event.reason() == null ? "" : " · " + event.reason()));
        auditLogService.append(event.recordedBy(), order.getFacilityId(), "PURCHASE_ORDER_RECEIPT_REVERSED",
                "PurchaseOrder", order.getId().toString(), null, AuditDetails.of("number", order.getNumber(),
                        "grn", receipt.get().getReceiptNumber(), "deliveryStatus", order.getDeliveryStatus().name()));
    }

    // The same key again means the browser retried a submit that already went through.
    private Optional<PharmacyReceipt> earlierAttempt(String idempotencyKey, PurchaseOrder order) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            return Optional.empty();
        }
        Optional<PharmacyReceipt> earlier = transactionRepository.findByIdempotencyKey(idempotencyKey)
                .flatMap(transaction -> receiptRepository.findByTransactionId(transaction.getId()));
        if (earlier.isPresent() && !order.getId().equals(earlier.get().getPurchaseOrderId())) {
            throw new PharmacyValidationException("This request was already used for another receipt. Reload the page and try again.");
        }
        return earlier;
    }

    private Facility requireOpen(UUID facilityId) {
        Facility facility = facilityRepository.findById(facilityId).orElseThrow(FacilityNotFoundException::new);
        if (!facility.isActive()) {
            throw new PharmacyValidationException(facility.getName() + " is closed, so it can't receive stock.");
        }
        return facility;
    }
}
