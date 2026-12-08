package co.ehealth.platform.pharmacy.stock;

import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.facility.Facility;
import co.ehealth.platform.facility.FacilityNotFoundException;
import co.ehealth.platform.facility.FacilityRepository;
import co.ehealth.platform.pharmacy.receiving.PharmacyBatchResolver;
import co.ehealth.platform.pharmacy.receiving.ReceivedEntryLocator;
import co.ehealth.platform.pharmacy.receiving.ReceiptLineValidator;
import co.ehealth.platform.pharmacy.serial.SerialUnitService;
import co.ehealth.platform.pharmacy.supplier.PharmacySupplier;
import co.ehealth.platform.pharmacy.supplier.PharmacySupplierRepository;
import co.ehealth.platform.pharmacy.supplier.SupplierNotFoundException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;

// The receiving workflow — plan section 8. One receipt command posts
// every line atomically through PharmacyStockLedgerService (rule 7:
// "atomically commit stock, dispensing and audit") — either the whole
// receipt lands, or none of it does; there is no partial-lines-posted
// state. "Review before posting" (plan section 11) is the frontend's
// job (a confirm step before this call), not a persisted draft this
// service can save and reopen (ReceiptStatus's own why-note on that
// simplification).
@Service
public class PharmacyReceiptService {

    private final PharmacyProductRepository productRepository;
    private final PharmacyFacilityProductRepository facilityProductRepository;
    private final PharmacyReceiptRepository receiptRepository;
    private final PharmacyReceiptLineRepository receiptLineRepository;
    private final PharmacySupplierRepository supplierRepository;
    private final PharmacyStockLedgerService stockLedgerService;
    private final PharmacyStockLocationService stockLocationService;
    private final FacilityRepository facilityRepository;
    private final AuditLogService auditLogService;
    private final ReceiptLineValidator lineValidator;
    private final PharmacyBatchResolver batchResolver;
    private final SerialUnitService serialUnitService;
    private final ReceivedEntryLocator receivedEntryLocator;
    private final ObjectMapper objectMapper;
    private final ApplicationEventPublisher eventPublisher;

    public PharmacyReceiptService(PharmacyProductRepository productRepository,
                                   PharmacyFacilityProductRepository facilityProductRepository,
                                   PharmacyReceiptRepository receiptRepository,
                                   PharmacyReceiptLineRepository receiptLineRepository,
                                   PharmacySupplierRepository supplierRepository,
                                   PharmacyStockLedgerService stockLedgerService,
                                   PharmacyStockLocationService stockLocationService,
                                   FacilityRepository facilityRepository, AuditLogService auditLogService,
                                   ReceiptLineValidator lineValidator, PharmacyBatchResolver batchResolver,
                                   SerialUnitService serialUnitService, ReceivedEntryLocator receivedEntryLocator,
                                   ObjectMapper objectMapper, ApplicationEventPublisher eventPublisher) {
        this.productRepository = productRepository;
        this.eventPublisher = eventPublisher;
        this.facilityProductRepository = facilityProductRepository;
        this.receiptRepository = receiptRepository;
        this.receiptLineRepository = receiptLineRepository;
        this.supplierRepository = supplierRepository;
        this.stockLedgerService = stockLedgerService;
        this.stockLocationService = stockLocationService;
        this.facilityRepository = facilityRepository;
        this.auditLogService = auditLogService;
        this.lineValidator = lineValidator;
        this.batchResolver = batchResolver;
        this.serialUnitService = serialUnitService;
        this.receivedEntryLocator = receivedEntryLocator;
        this.objectMapper = objectMapper;
    }

    // What the receiver said about a line at the door. acceptedQuantity is
    // how many of the delivered units go on the shelf; the rest are refused.
    public record LineFlag(ReceiptFlagReason reason, String note, Integer acceptedQuantity) {
    }

    // baseQuantity is the quantity DELIVERED; stockedQuantity() is what the
    // pharmacy actually accepts (equal unless the line is flagged).
    public record ReceiveLineCommand(UUID productId, String manufacturer, String lotNumber, LocalDate expiryDate,
                                      ExpiryPrecision expiryPrecision, Integer packs, Integer packSizeUsed,
                                      Integer baseQuantity, List<String> serialNumbers, BigDecimal temperatureC,
                                      Boolean coldBoxIntact, LineFlag flag) {

        // A full date with no stated precision means exactly that date.
        public ReceiveLineCommand {
            if (expiryDate != null && expiryPrecision == null) {
                expiryPrecision = ExpiryPrecision.DAY;
            }
            serialNumbers = serialNumbers == null ? List.of() : serialNumbers;
        }

        public int stockedQuantity() {
            return flag == null ? baseQuantity : flag.acceptedQuantity();
        }

        public int rejectedQuantity() {
            return baseQuantity - stockedQuantity();
        }
    }

    public record ReceiveStockCommand(UUID facilityId, UUID supplierId, String invoiceNumber,
                                       String sourceReference, String supplierName,
                                       List<ReceiveLineCommand> lines) {
    }

    /**
     * Makes a receipt the GRN of a purchase order. lines holds one entry per
     * command line, in the same order: which order line it receives, and the
     * invoice's pack cost if one was recorded.
     */
    public record OrderLink(UUID purchaseOrderId, String checkedByName, List<OrderLineLink> lines) {
    }

    public record OrderLineLink(UUID purchaseOrderLineId, BigDecimal invoicePackCost) {
    }

    @Transactional
    public PharmacyReceipt receive(ReceiveStockCommand command, String idempotencyKey, UUID actorUserId,
                                    String actorName) {
        return post(command, null, idempotencyKey, actorUserId, actorName);
    }

    /**
     * A GRN: the same posting as any receipt, numbered GRN-…, and linked to the
     * order and its lines. The supplier may have been archived since the order
     * went out; the delivery is still received from it.
     */
    @Transactional
    public PharmacyReceipt receiveForOrder(ReceiveStockCommand command, OrderLink link, String idempotencyKey,
                                           UUID actorUserId, String actorName) {
        if (link == null || link.purchaseOrderId() == null || link.lines().size() != command.lines().size()) {
            throw new IllegalArgumentException("Every GRN line needs its purchase order line");
        }
        return post(command, link, idempotencyKey, actorUserId, actorName);
    }

    private PharmacyReceipt post(ReceiveStockCommand command, OrderLink link, String idempotencyKey,
                                 UUID actorUserId, String actorName) {
        Facility facility = facilityRepository.findById(command.facilityId())
                .orElseThrow(FacilityNotFoundException::new);
        PharmacyStockLocation location = stockLocationService.getOrCreateMainLocation(facility.getId());
        PharmacySupplier supplier = resolveSupplier(command.supplierId(), link != null);

        List<ResolvedLine> resolvedLines = resolveLines(command, facility, actorUserId, actorName);
        List<PharmacyStockLedgerService.EntryRequest> entryRequests = entryRequestsFor(resolvedLines, location);
        if (entryRequests.isEmpty()) {
            throw new PharmacyValidationException(
                    "Every line was refused, so there is nothing to stock. Cancel this receipt instead.");
        }

        PharmacyStockTransaction transaction = stockLedgerService.postEntries(StockTransactionType.RECEIPT,
                facility.getId(), actorUserId, actorName, null, command.sourceReference(), idempotencyKey,
                hashBody(command), new LedgerContext(null, supplier == null ? null : supplier.getId(), null, null, null),
                entryRequests);

        // Idempotent replay — postEntries() returned the ORIGINAL
        // transaction from a prior identical call, so the receipt for it
        // already exists too; return that instead of inserting a duplicate.
        var existingReceipt = receiptRepository.findByTransactionId(transaction.getId());
        if (existingReceipt.isPresent()) {
            return existingReceipt.get();
        }

        PharmacyReceipt newReceipt = new PharmacyReceipt(facility.getId(), location.getId(),
                link == null ? nextReceiptNumber() : nextGrnNumber(), supplier == null ? null : supplier.getId(),
                command.invoiceNumber(), command.sourceReference(), recordedSupplierName(command, supplier),
                actorUserId, actorName, transaction.getCreatedAt(), transaction.getId());
        if (link != null) {
            newReceipt.linkToOrder(link.purchaseOrderId(), link.checkedByName());
        }
        PharmacyReceipt receipt = receiptRepository.save(newReceipt);
        List<PharmacyReceiptLine> receiptLines = new ArrayList<>(resolvedLines.size());
        for (int i = 0; i < resolvedLines.size(); i++) {
            PharmacyReceiptLine receiptLine = toReceiptLine(receipt, resolvedLines.get(i));
            if (link != null) {
                OrderLineLink lineLink = link.lines().get(i);
                receiptLine.linkToOrderLine(lineLink.purchaseOrderLineId(), lineLink.invoicePackCost());
            }
            receiptLines.add(receiptLine);
        }
        receiptLineRepository.saveAll(receiptLines);
        registerSerials(transaction, resolvedLines);
        publishIntake(facility.getId(), actorUserId, transaction.getId(), resolvedLines);

        auditLogService.append(actorUserId, facility.getId(), link == null ? "STOCK_RECEIVED" : "STOCK_RECEIVED_GRN",
                "PharmacyReceipt", receipt.getId().toString(), null, serializeReceiptSummary(command));

        return receipt;
    }

    // Lets listeners (the scheduled-medicines register) react to what was
    // actually stocked, not what was delivered.
    private void publishIntake(UUID facilityId, UUID actorUserId, UUID transactionId,
                               List<ResolvedLine> resolvedLines) {
        List<StockIntakeEvent.IntakeLot> lots = resolvedLines.stream()
                .filter(resolved -> resolved.line().stockedQuantity() > 0)
                .map(resolved -> new StockIntakeEvent.IntakeLot(resolved.product().getId(),
                        resolved.line().lotNumber(), resolved.line().stockedQuantity()))
                .toList();
        eventPublisher.publishEvent(new StockIntakeEvent(facilityId, actorUserId, transactionId, false, lots));
    }

    private record ResolvedLine(ReceiveLineCommand line, PharmacyProduct product, UUID batchId) {
    }

    private List<ResolvedLine> resolveLines(ReceiveStockCommand command, Facility facility, UUID actorUserId,
                                            String actorName) {
        List<ResolvedLine> resolvedLines = new ArrayList<>();
        for (ReceiveLineCommand line : command.lines()) {
            PharmacyProduct product = productRepository.findById(line.productId())
                    .orElseThrow(PharmacyProductNotFoundException::new);
            requireReceivable(product, facility);
            lineValidator.validate(product, line);
            // A fully refused line stocks nothing, so it gets no lot either.
            UUID batchId = line.stockedQuantity() == 0 ? null : batchResolver.resolveReceipt(product, line.manufacturer(),
                    line.lotNumber(), line.expiryDate(), line.expiryPrecision(), actorUserId, actorName).getId();
            resolvedLines.add(new ResolvedLine(line, product, batchId));
        }
        return resolvedLines;
    }

    private void requireReceivable(PharmacyProduct product, Facility facility) {
        if (!product.isActive()) {
            throw new ProductArchivedException();
        }
        // A clinic that has dropped the product from its list cannot receive it either.
        if (facilityProductRepository.findByProductIdAndFacilityId(product.getId(), facility.getId())
                .filter(PharmacyFacilityProduct::isActive).isEmpty()) {
            throw new ProductNotStockedAtFacilityException();
        }
    }

    private List<PharmacyStockLedgerService.EntryRequest> entryRequestsFor(List<ResolvedLine> resolvedLines,
                                                                           PharmacyStockLocation location) {
        return resolvedLines.stream()
                .filter(resolved -> resolved.line().stockedQuantity() > 0)
                .map(resolved -> new PharmacyStockLedgerService.EntryRequest(resolved.product().getId(),
                        resolved.batchId(), location.getId(), StockBucket.AVAILABLE,
                        resolved.line().stockedQuantity()))
                .toList();
    }

    private PharmacyReceiptLine toReceiptLine(PharmacyReceipt receipt, ResolvedLine resolved) {
        ReceiveLineCommand line = resolved.line();
        LineFlag flag = line.flag();
        return new PharmacyReceiptLine(receipt.getId(), line.productId(), line.manufacturer(), line.lotNumber(),
                line.expiryDate(), line.expiryPrecision(), line.packs(), line.packSizeUsed(),
                line.stockedQuantity(), resolved.batchId(), line.rejectedQuantity(),
                flag == null ? null : flag.reason(), flag == null ? null : flag.note(), line.temperatureC(),
                line.coldBoxIntact());
    }

    // Serial numbers are registered against the very ledger entry that
    // brought the units in, so a serial can never exist without its stock.
    private void registerSerials(PharmacyStockTransaction transaction, List<ResolvedLine> resolvedLines) {
        List<ResolvedLine> serialLines = resolvedLines.stream()
                .filter(resolved -> resolved.product().isSerialTracked() && resolved.line().stockedQuantity() > 0)
                .toList();
        if (serialLines.isEmpty()) {
            return;
        }
        Map<UUID, UUID> entryIdByProduct = receivedEntryLocator.entryIdByProduct(transaction.getId());
        for (ResolvedLine resolved : serialLines) {
            serialUnitService.registerSerials(resolved.product().getId(), resolved.batchId(),
                    resolved.line().serialNumbers(), entryIdByProduct.get(resolved.product().getId()));
        }
    }

    private PharmacySupplier resolveSupplier(UUID supplierId, boolean againstOrder) {
        if (supplierId == null) {
            return null;
        }
        PharmacySupplier supplier = supplierRepository.findById(supplierId)
                .orElseThrow(SupplierNotFoundException::new);
        if (!supplier.isActive() && !againstOrder) {
            throw new PharmacyValidationException("\"" + supplier.getName()
                    + "\" is inactive. Make the supplier active or choose another one.");
        }
        return supplier;
    }

    // The name written on the receipt is the supplier's name at the time of
    // receiving, so later renames or merges never rewrite what the paperwork said.
    private String recordedSupplierName(ReceiveStockCommand command, PharmacySupplier supplier) {
        return supplier != null ? supplier.getName() : command.supplierName();
    }

    private String nextReceiptNumber() {
        return String.format("RCV-%06d", receiptRepository.nextReceiptNumberValue());
    }

    private String nextGrnNumber() {
        return String.format("GRN-%06d", receiptRepository.nextGrnNumberValue());
    }

    // Canonical, order-independent-by-field-but-order-preserving-by-line
    // representation of the command's business content — used only to
    // detect "same idempotency key, different request" (IdempotencyConflictException),
    // never persisted or returned to the caller.
    private String hashBody(ReceiveStockCommand command) {
        try {
            String canonical = objectMapper.writeValueAsString(command);
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException | com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("Failed to hash receipt body", e);
        }
    }

    private String serializeReceiptSummary(ReceiveStockCommand command) {
        try {
            int totalLines = command.lines().size();
            long totalQuantity = command.lines().stream().mapToLong(ReceiveLineCommand::stockedQuantity).sum();
            return objectMapper.writeValueAsString(new ReceiptSummary(totalLines, totalQuantity,
                    command.sourceReference()));
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            return null;
        }
    }

    private record ReceiptSummary(int lines, long totalQuantity, String sourceReference) {
    }
}
