package co.ehealth.platform.pharmacy.purchasing;

import co.ehealth.platform.core.security.AuthenticatedPrincipal;
import co.ehealth.platform.core.tenant.ModuleCode;
import co.ehealth.platform.facility.FacilityAccess;
import co.ehealth.platform.identity.PermissionLevel;
import co.ehealth.platform.identity.PermissionService;
import co.ehealth.platform.identity.User;
import co.ehealth.platform.identity.UserRepository;
import co.ehealth.platform.pharmacy.purchasing.PurchaseOrder.Person;
import co.ehealth.platform.pharmacy.purchasing.PurchaseOrderReceivingService.LineReceipt;
import co.ehealth.platform.pharmacy.purchasing.PurchaseOrderReceivingService.ReceiveCommand;
import co.ehealth.platform.pharmacy.receiving.ReceiptReversalService;
import co.ehealth.platform.pharmacy.stock.PharmacyReceipt;
import co.ehealth.platform.pharmacy.stock.PharmacyReceiptRepository;
import co.ehealth.platform.pharmacy.stock.PharmacyValidationException;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

// Pharmacy > Ordering & Receiving > Receive orders: the receive form for a
// posted order, issuing a GRN, closing an order short, and the GRNs
// themselves (list, view, reverse). Reading needs Pharmacy view access;
// changing stock needs manage access; everything is limited to the clinics
// the person works at (FacilityAccess).
@RestController
@RequestMapping("/api/v1/pharmacy")
public class PurchaseOrderReceivingController {

    static final String IDEMPOTENCY_HEADER = "Idempotency-Key";

    private final PurchaseOrderReceivingService receivingService;
    private final PurchaseOrderReceivingQuery receivingQuery;
    private final PurchaseOrderDetailQuery detailQuery;
    private final ReceiptReversalService reversalService;
    private final PharmacyReceiptRepository receiptRepository;
    private final FacilityAccess facilityAccess;
    private final PermissionService permissionService;
    private final UserRepository userRepository;

    public PurchaseOrderReceivingController(PurchaseOrderReceivingService receivingService,
                                            PurchaseOrderReceivingQuery receivingQuery,
                                            PurchaseOrderDetailQuery detailQuery, ReceiptReversalService reversalService,
                                            PharmacyReceiptRepository receiptRepository, FacilityAccess facilityAccess,
                                            PermissionService permissionService, UserRepository userRepository) {
        this.receivingService = receivingService;
        this.receivingQuery = receivingQuery;
        this.detailQuery = detailQuery;
        this.reversalService = reversalService;
        this.receiptRepository = receiptRepository;
        this.facilityAccess = facilityAccess;
        this.permissionService = permissionService;
        this.userRepository = userRepository;
    }

    @GetMapping("/purchase-orders/{id}/receive-form")
    public ResponseEntity<PurchaseOrderReceivingQuery.ReceiveForm> receiveForm(@PathVariable UUID id,
                                                                               @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.VIEW);
        return ResponseEntity.ok(receivingQuery.receiveForm(id, principal.userId(), canManage()));
    }

    @PostMapping("/purchase-orders/{id}/receipts")
    public ResponseEntity<PurchaseOrderReceivingQuery.Grn> receive(@PathVariable UUID id, @RequestBody ReceiveRequest request,
                                                                   @RequestHeader(value = IDEMPOTENCY_HEADER, required = false) String idempotencyKey,
                                                                   @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.MANAGE);
        PharmacyReceipt receipt = receivingService.receive(id, request.command(), idempotencyKey, actor(principal));
        return ResponseEntity.status(HttpStatus.CREATED).body(receivingQuery.grn(receipt.getId(), principal.userId(), true));
    }

    @PostMapping("/purchase-orders/{id}/close-short")
    public ResponseEntity<PurchaseOrderDetailQuery.Detail> closeShort(@PathVariable UUID id, @RequestBody ReasonRequest request,
                                                                      @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.MANAGE);
        receivingService.closeShort(id, request.reason(), request.version(), actor(principal));
        return ResponseEntity.ok(detailQuery.detail(id, principal.userId(), true));
    }

    @GetMapping("/grns")
    public ResponseEntity<PurchaseOrderReceivingQuery.GrnPage> grns(@RequestParam(required = false) UUID facilityId,
                                                                    @RequestParam(required = false) UUID supplierId,
                                                                    @RequestParam(required = false) String status,
                                                                    @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                                                    @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                                                    @RequestParam(required = false) String q,
                                                                    @RequestParam(defaultValue = "0") int page,
                                                                    @RequestParam(defaultValue = "25") int size,
                                                                    @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.VIEW);
        if (from != null && to != null && to.isBefore(from)) {
            throw new PharmacyValidationException("The end date can't be before the start date.");
        }
        if (status != null && !status.isBlank() && !List.of("ALL", "POSTED", "REVERSED").contains(status)) {
            throw new PharmacyValidationException("Unknown GRN status \"" + status + "\".");
        }
        return ResponseEntity.ok(receivingQuery.grns(new PurchaseOrderReceivingQuery.GrnFilters(facilityId, supplierId,
                status, from, to, q), facilityAccess.facilityIds(principal.userId()), page, size));
    }

    @GetMapping("/grns/{receiptId}")
    public ResponseEntity<PurchaseOrderReceivingQuery.Grn> grn(@PathVariable UUID receiptId,
                                                               @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.VIEW);
        return ResponseEntity.ok(receivingQuery.grn(receiptId, principal.userId(), canManage()));
    }

    /** Takes the GRN's stock back off the shelf (only while it's unused); its packs are owed on the order again. */
    @PostMapping("/grns/{receiptId}/reverse")
    public ResponseEntity<PurchaseOrderReceivingQuery.Grn> reverse(@PathVariable UUID receiptId, @RequestBody ReasonRequest request,
                                                                   @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.MANAGE);
        PharmacyReceipt receipt = receiptRepository.findById(receiptId).filter(r -> r.getPurchaseOrderId() != null)
                .orElseThrow(GrnNotFoundException::new);
        facilityAccess.require(principal.userId(), receipt.getFacilityId());
        String reason = PurchaseOrderRules.text(request.reason(), 500, "The reason");
        if (reason == null) {
            throw new PharmacyValidationException("Give a reason for reversing the GRN, for example the wrong order was received.");
        }
        Person actor = actor(principal);
        reversalService.reverse(receiptId, reason, actor.id(), actor.name());
        return ResponseEntity.ok(receivingQuery.grn(receiptId, principal.userId(), true));
    }

    public record ReceiveRequest(Long version, String invoiceNumber, String checkedByName, List<LineReceipt> lines) {
        ReceiveCommand command() {
            return new ReceiveCommand(version, invoiceNumber, checkedByName, lines);
        }
    }

    public record ReasonRequest(String reason, Long version) {
    }

    private boolean canManage() {
        return permissionService.hasAccess(ModuleCode.PHRM, PermissionLevel.MANAGE);
    }

    private Person actor(AuthenticatedPrincipal principal) {
        User user = userRepository.findById(principal.userId()).orElseThrow();
        return new Person(user.getId(), user.getFirstName() + " " + user.getLastName());
    }
}
