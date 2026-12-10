package co.ehealth.platform.pharmacy.stock;

import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.core.audit.AuditDetails;
import co.ehealth.platform.core.tenant.ModuleCode;
import co.ehealth.platform.facility.Facility;
import co.ehealth.platform.facility.FacilityNotFoundException;
import co.ehealth.platform.facility.FacilityRepository;
import co.ehealth.platform.facility.FacilityAccess;
import co.ehealth.platform.identity.PermissionLevel;
import co.ehealth.platform.identity.PermissionService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class InterFacilityTransferService {

    private final PharmacyStockTransferRepository transferRepository;
    private final PharmacyStockTransferLineRepository lineRepository;
    private final PharmacyStockTransferAllocationRepository allocationRepository;
    private final FacilityRepository facilityRepository;
    private final FacilityAccess facilityAccess;
    private final PharmacyProductRepository productRepository;
    private final PharmacyFacilityProductRepository facilityProductRepository;
    private final PharmacyBatchRepository batchRepository;
    private final PharmacyStockAccountRepository stockAccountRepository;
    private final PharmacyStockLocationService locationService;
    private final PharmacyStockLedgerService ledgerService;
    private final PharmacyProductService productService;
    private final PermissionService permissionService;
    private final AuditLogService auditLogService;
    private final Clock clock;

    public InterFacilityTransferService(PharmacyStockTransferRepository transferRepository,
                                         PharmacyStockTransferLineRepository lineRepository,
                                         PharmacyStockTransferAllocationRepository allocationRepository,
                                         FacilityRepository facilityRepository,
                                         FacilityAccess facilityAccess,
                                         PharmacyProductRepository productRepository,
                                         PharmacyFacilityProductRepository facilityProductRepository,
                                         PharmacyBatchRepository batchRepository,
                                         PharmacyStockAccountRepository stockAccountRepository,
                                         PharmacyStockLocationService locationService,
                                         PharmacyStockLedgerService ledgerService,
                                         PharmacyProductService productService,
                                         PermissionService permissionService,
                                         AuditLogService auditLogService, Clock clock) {
        this.transferRepository = transferRepository;
        this.lineRepository = lineRepository;
        this.allocationRepository = allocationRepository;
        this.facilityRepository = facilityRepository;
        this.facilityAccess = facilityAccess;
        this.productRepository = productRepository;
        this.facilityProductRepository = facilityProductRepository;
        this.batchRepository = batchRepository;
        this.stockAccountRepository = stockAccountRepository;
        this.locationService = locationService;
        this.ledgerService = ledgerService;
        this.productService = productService;
        this.permissionService = permissionService;
        this.auditLogService = auditLogService;
        this.clock = clock;
    }

    public record RequestedLine(UUID productId, int quantity) { }
    public record CreateCommand(UUID sourceFacilityId, UUID destinationFacilityId, String reason,
                                List<RequestedLine> lines) { }
    public record ReceiptLine(UUID allocationId, int receivedQuantity, int damagedQuantity, String varianceNote) { }

    @Transactional
    public TransferView create(CreateCommand command, StockActor actor) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.MANAGE);
        Facility source = requireFacility(command.sourceFacilityId());
        Facility destination = requireFacility(command.destinationFacilityId());
        facilityAccess.require(actor.userId(), source.getId());
        if (source.getId().equals(destination.getId())) {
            throw badRequest("Choose a receiving facility different from the sending facility.");
        }
        String reason = cleanReason(command.reason());
        if (command.lines() == null || command.lines().isEmpty() || command.lines().size() > 100) {
            throw badRequest("Add between 1 and 100 products to the transfer.");
        }
        Set<UUID> productIds = new HashSet<>();
        for (RequestedLine requested : command.lines()) {
            if (requested == null || requested.productId() == null || requested.quantity() <= 0) {
                throw badRequest("Every transfer line needs a product and a quantity greater than zero.");
            }
            if (!productIds.add(requested.productId())) {
                throw badRequest("A product can appear only once in a transfer.");
            }
            PharmacyProduct product = requireProduct(requested.productId());
            if (!product.isActive()) throw badRequest(product.getDisplayName() + " is archived.");
            if (product.isSerialTracked()) {
                throw badRequest("Serial-tracked products cannot be transferred yet: " + product.getDisplayName() + ".");
            }
            requireStockedAt(product.getId(), source.getId(), source.getName());
        }

        String transferNumber = "TRF-" + clock.instant().toString().substring(0, 10).replace("-", "")
                + "-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        PharmacyStockTransfer transfer = transferRepository.save(new PharmacyStockTransfer(transferNumber,
                source.getId(), destination.getId(), reason, actor.userId(), actor.name(), clock.instant()));
        lineRepository.saveAll(command.lines().stream().map(line -> new PharmacyStockTransferLine(
                transfer.getId(), line.productId(), line.quantity())).toList());
        auditLogService.append(actor.userId(), source.getId(), "STOCK_TRANSFER_INITIATED", "PharmacyStockTransfer",
                transfer.getId().toString(), null, AuditDetails.of("transferNumber", transferNumber,
                        "destinationFacility", destination.getName(), "reason", reason));
        return view(transfer);
    }

    @Transactional(readOnly = true)
    public List<TransferView> list(UUID facilityId) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.VIEW);
        requireFacility(facilityId);
        return transferRepository.findBySourceFacilityIdOrDestinationFacilityIdOrderByInitiatedAtDesc(
                        facilityId, facilityId).stream().map(this::view).toList();
    }

    @Transactional(readOnly = true)
    public List<TransferFacilityView> availableFacilities(UUID sourceFacilityId, StockActor actor) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.MANAGE);
        Facility source = requireFacility(sourceFacilityId);
        facilityAccess.require(actor.userId(), source.getId());
        return facilityRepository.findByActiveTrueOrderByNameAsc().stream()
                .filter(facility -> !facility.getId().equals(sourceFacilityId))
                .map(facility -> new TransferFacilityView(facility.getId(), facility.getName(), facility.getType().name()))
                .toList();
    }

    @Transactional(readOnly = true)
    public TransferView get(UUID transferId, StockActor actor) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.VIEW);
        PharmacyStockTransfer transfer = requireTransfer(transferId);
        Set<UUID> accessibleFacilityIds = facilityAccess.facilityIds(actor.userId());
        if (!accessibleFacilityIds.contains(transfer.getSourceFacilityId())
                && !accessibleFacilityIds.contains(transfer.getDestinationFacilityId())) {
            throw new co.ehealth.platform.facility.FacilityAccessDeniedException();
        }
        return view(transfer);
    }

    @Transactional
    public TransferView approve(UUID transferId, StockActor actor) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.MANAGE);
        PharmacyStockTransfer transfer = lockTransfer(transferId);
        if (transfer.getStatus() != StockTransferStatus.PENDING_APPROVAL) {
            throw conflict("Only transfers awaiting approval can be approved.");
        }
        Facility source = requireFacility(transfer.getSourceFacilityId());
        facilityAccess.require(actor.userId(), source.getId());
        PharmacyStockLocation sourceLocation = locationService.getOrCreateMainLocation(source.getId());
        LocalDate sourceDate = clock.instant().atZone(ZoneId.of(source.getTimezone())).toLocalDate();
        List<PharmacyStockTransferLine> lines = lineRepository.findByTransferIdOrderByIdAsc(transferId);
        List<PharmacyStockTransferAllocation> allocations = new ArrayList<>();
        List<PharmacyStockLedgerService.EntryRequest> dispatchEntries = new ArrayList<>();

        for (PharmacyStockTransferLine line : lines) {
            PharmacyProduct product = requireProduct(line.getProductId());
            if (product.isSerialTracked()) throw badRequest("Serial-tracked products cannot be transferred yet.");
            List<PharmacyBatch> fefoBatches = batchRepository.findByProductIdOrderByExpiryDateAsc(product.getId());
            Map<UUID, Long> availableByBatch = new HashMap<>();
            for (PharmacyStockAccount account : stockAccountRepository.findByProductIdAndLocationId(
                    product.getId(), sourceLocation.getId())) {
                if (account.getBucket() == StockBucket.AVAILABLE && account.getQuantity() > 0) {
                    availableByBatch.merge(account.getBatchId(), account.getQuantity(), Long::sum);
                }
            }

            int remaining = line.getRequestedQuantity();
            for (PharmacyBatch batch : fefoBatches) {
                if (remaining == 0) break;
                long available = availableByBatch.getOrDefault(batch.getId(), 0L);
                if (available <= 0 || batch.isExpiredAsOf(sourceDate)) continue;
                int picked = (int) Math.min(available, remaining);
                allocations.add(new PharmacyStockTransferAllocation(line.getId(), batch.getId(), picked));
                dispatchEntries.add(new PharmacyStockLedgerService.EntryRequest(product.getId(), batch.getId(),
                        sourceLocation.getId(), StockBucket.AVAILABLE, -picked));
                remaining -= picked;
            }
            if (remaining > 0) {
                throw badRequest("Insufficient unexpired stock of " + product.getDisplayName()
                        + " at the sending facility to approve this transfer.");
            }
        }

        if (lines.isEmpty() || dispatchEntries.isEmpty()) throw badRequest("This transfer has no stock lines to dispatch.");
        allocationRepository.saveAll(allocations);
        String bodyHash = sha256(transfer.getId() + ":dispatch");
        PharmacyStockTransaction dispatch = ledgerService.postEntries(StockTransactionType.TRANSFER_DISPATCH,
                source.getId(), actor.userId(), actor.name(), "Transfer " + transfer.getTransferNumber() + ": "
                        + transfer.getReason(), transfer.getTransferNumber(), "stock-transfer:" + transfer.getId() + ":dispatch",
                bodyHash, dispatchEntries);
        transfer.approve(actor.userId(), actor.name(), clock.instant(), dispatch.getId());
        auditLogService.append(actor.userId(), source.getId(), "STOCK_TRANSFER_APPROVED", "PharmacyStockTransfer",
                transfer.getId().toString(), AuditDetails.of("status", "PENDING_APPROVAL"),
                AuditDetails.of("status", "IN_TRANSIT", "batchAllocation", "FEFO"));
        return view(transfer);
    }

    @Transactional
    public TransferView receive(UUID transferId, UUID receivingFacilityId, List<ReceiptLine> receivedLines,
                                StockActor actor) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.MANAGE);
        PharmacyStockTransfer transfer = lockTransfer(transferId);
        if (!transfer.getDestinationFacilityId().equals(receivingFacilityId)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Receive this transfer at its destination facility.");
        }
        facilityAccess.require(actor.userId(), transfer.getDestinationFacilityId());
        if (transfer.getStatus() != StockTransferStatus.IN_TRANSIT) {
            throw conflict("Only an approved transfer in transit can be received.");
        }
        List<PharmacyStockTransferLine> lines = lineRepository.findByTransferIdOrderByIdAsc(transferId);
        List<UUID> lineIds = lines.stream().map(PharmacyStockTransferLine::getId).toList();
        List<PharmacyStockTransferAllocation> allocations = allocationRepository.findByTransferLineIdInOrderByTransferLineIdAsc(lineIds);
        if (receivedLines == null || receivedLines.size() != allocations.size()) {
            throw badRequest("Record the received and damaged quantity for every dispatched batch.");
        }
        Map<UUID, ReceiptLine> inputByAllocation = new HashMap<>();
        for (ReceiptLine input : receivedLines) {
            if (input == null || input.allocationId() == null || inputByAllocation.put(input.allocationId(), input) != null) {
                throw badRequest("Each dispatched batch must be recorded once.");
            }
        }
        Set<UUID> allocationIds = allocations.stream().map(PharmacyStockTransferAllocation::getId)
                .collect(java.util.stream.Collectors.toSet());
        if (!allocationIds.equals(inputByAllocation.keySet())) throw badRequest("The received batch list does not match this transfer.");

        Facility destination = requireFacility(transfer.getDestinationFacilityId());
        PharmacyStockLocation destinationLocation = locationService.getOrCreateMainLocation(destination.getId());
        List<PharmacyStockLedgerService.EntryRequest> receiptEntries = new ArrayList<>();
        List<PharmacyStockLedgerService.EntryRequest> damageEntries = new ArrayList<>();
        for (PharmacyStockTransferAllocation allocation : allocations) {
            ReceiptLine input = inputByAllocation.get(allocation.getId());
            int received = input.receivedQuantity();
            int damaged = input.damagedQuantity();
            if (received < 0 || damaged < 0 || received > allocation.getDispatchedQuantity() || damaged > received) {
                throw badRequest("Received quantity must be between zero and the dispatched quantity; damaged quantity cannot exceed received quantity.");
            }
            boolean variance = received < allocation.getDispatchedQuantity() || damaged > 0;
            String note = input.varianceNote() == null ? "" : input.varianceNote().trim();
            if (variance && note.length() < 3) {
                throw badRequest("Explain every shortage or damaged batch in at least 3 characters.");
            }
            PharmacyStockTransferLine line = lines.stream().filter(candidate -> candidate.getId().equals(
                    allocation.getTransferLineId())).findFirst().orElseThrow();
            productService.ensureStocked(line.getProductId(), destination.getId());
            if (received > 0) {
                receiptEntries.add(new PharmacyStockLedgerService.EntryRequest(line.getProductId(), allocation.getBatchId(),
                        destinationLocation.getId(), StockBucket.AVAILABLE, received));
            }
            if (damaged > 0) {
                damageEntries.add(new PharmacyStockLedgerService.EntryRequest(line.getProductId(), allocation.getBatchId(),
                        destinationLocation.getId(), StockBucket.AVAILABLE, -damaged));
            }
            allocation.recordReceipt(received, damaged, variance ? note : null);
        }
        allocationRepository.saveAll(allocations);

        PharmacyStockTransaction receipt = receiptEntries.isEmpty() ? null : ledgerService.postEntries(
                StockTransactionType.TRANSFER_RECEIPT, destination.getId(), actor.userId(), actor.name(),
                "Received transfer " + transfer.getTransferNumber(), transfer.getTransferNumber(),
                "stock-transfer:" + transfer.getId() + ":receipt", sha256(transfer.getId() + ":receipt"), receiptEntries);
        PharmacyStockTransaction damage = damageEntries.isEmpty() ? null : ledgerService.postEntries(
                StockTransactionType.WRITE_OFF, destination.getId(), actor.userId(), actor.name(),
                "Transfer damage " + transfer.getTransferNumber(), transfer.getTransferNumber(),
                "stock-transfer:" + transfer.getId() + ":damage", sha256(transfer.getId() + ":damage"), damageEntries);
        transfer.receive(actor.userId(), actor.name(), clock.instant(), receipt == null ? null : receipt.getId(),
                damage == null ? null : damage.getId());
        auditLogService.append(actor.userId(), destination.getId(), "STOCK_TRANSFER_RECEIVED", "PharmacyStockTransfer",
                transfer.getId().toString(), AuditDetails.of("status", "IN_TRANSIT"),
                AuditDetails.of("status", "RECEIVED", "variancesRecorded", true));
        return view(transfer);
    }

    private TransferView view(PharmacyStockTransfer transfer) {
        Facility source = requireFacility(transfer.getSourceFacilityId());
        Facility destination = requireFacility(transfer.getDestinationFacilityId());
        List<PharmacyStockTransferLine> lines = lineRepository.findByTransferIdOrderByIdAsc(transfer.getId());
        List<UUID> lineIds = lines.stream().map(PharmacyStockTransferLine::getId).toList();
        List<PharmacyStockTransferAllocation> allocations = lineIds.isEmpty() ? List.of()
                : allocationRepository.findByTransferLineIdInOrderByTransferLineIdAsc(lineIds);
        Map<UUID, List<PharmacyStockTransferAllocation>> allocationsByLine = allocations.stream()
                .collect(java.util.stream.Collectors.groupingBy(PharmacyStockTransferAllocation::getTransferLineId));
        List<TransferLineView> lineViews = lines.stream().map(line -> {
            PharmacyProduct product = requireProduct(line.getProductId());
            List<AllocationView> allocationViews = allocationsByLine.getOrDefault(line.getId(), List.of()).stream()
                    .map(allocation -> {
                        PharmacyBatch batch = batchRepository.findById(allocation.getBatchId()).orElseThrow();
                        int received = allocation.getReceivedQuantity() == null ? 0 : allocation.getReceivedQuantity();
                        int shortage = allocation.getReceivedQuantity() == null ? 0
                                : allocation.getDispatchedQuantity() - allocation.getReceivedQuantity();
                        return new AllocationView(allocation.getId(), allocation.getBatchId(), batch.getLotNumber(),
                                batch.getExpiryDate(), allocation.getDispatchedQuantity(), allocation.getReceivedQuantity(),
                                allocation.getDamagedQuantity(), shortage, allocation.getVarianceNote());
                    }).toList();
            return new TransferLineView(line.getId(), product.getId(), product.getCode(), product.getDisplayName(),
                    product.getBaseUnit().name(), line.getRequestedQuantity(), allocationViews);
        }).toList();
        return new TransferView(transfer.getId(), transfer.getTransferNumber(), transfer.getSourceFacilityId(),
                source.getName(), transfer.getDestinationFacilityId(), destination.getName(), transfer.getReason(),
                transfer.getStatus().name(), transfer.getInitiatedByName(), transfer.getInitiatedAt(),
                transfer.getApprovedByName(), transfer.getApprovedAt(), transfer.getReceivedByName(),
                transfer.getReceivedAt(), transfer.getDispatchTransactionId(), transfer.getReceiptTransactionId(),
                transfer.getDamageTransactionId(), lineViews);
    }

    private void requireStockedAt(UUID productId, UUID facilityId, String facilityName) {
        if (facilityProductRepository.findByProductIdAndFacilityId(productId, facilityId)
                .filter(PharmacyFacilityProduct::isActive).isEmpty()) {
            throw badRequest("This product is not active in the stock catalogue at " + facilityName + ".");
        }
    }

    private String cleanReason(String reason) {
        String clean = reason == null ? "" : reason.trim();
        if (clean.length() < 3 || clean.length() > 500) {
            throw badRequest("Enter a transfer reason between 3 and 500 characters.");
        }
        return clean;
    }

    private Facility requireFacility(UUID id) {
        return facilityRepository.findById(id).filter(Facility::isActive).orElseThrow(FacilityNotFoundException::new);
    }

    private PharmacyProduct requireProduct(UUID id) {
        return productRepository.findById(id).orElseThrow(PharmacyProductNotFoundException::new);
    }

    private PharmacyStockTransfer requireTransfer(UUID id) {
        return transferRepository.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                "Inter-facility transfer not found."));
    }

    private PharmacyStockTransfer lockTransfer(UUID id) {
        return transferRepository.lockById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                "Inter-facility transfer not found."));
    }

    private ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }

    private static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(digest);
        } catch (Exception impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }

    public record AllocationView(UUID allocationId, UUID batchId, String lotNumber, LocalDate expiryDate,
                                 int dispatchedQuantity, Integer receivedQuantity, Integer damagedQuantity,
                                 int shortageQuantity, String varianceNote) { }
    public record TransferLineView(UUID lineId, UUID productId, String productCode, String productName,
                                   String baseUnit, int requestedQuantity, List<AllocationView> allocations) { }
    public record TransferView(UUID id, String transferNumber, UUID sourceFacilityId, String sourceFacilityName,
                               UUID destinationFacilityId, String destinationFacilityName, String reason,
                               String status, String initiatedByName, java.time.Instant initiatedAt,
                               String approvedByName, java.time.Instant approvedAt, String receivedByName,
                               java.time.Instant receivedAt, UUID dispatchTransactionId, UUID receiptTransactionId,
                               UUID damageTransactionId, List<TransferLineView> lines) { }
    public record TransferFacilityView(UUID id, String name, String type) { }
}
