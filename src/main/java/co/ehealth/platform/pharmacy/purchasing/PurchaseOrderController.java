package co.ehealth.platform.pharmacy.purchasing;

import co.ehealth.platform.core.security.AuthenticatedPrincipal;
import co.ehealth.platform.core.tenant.ModuleCode;
import co.ehealth.platform.facility.FacilityAccess;
import co.ehealth.platform.identity.PermissionLevel;
import co.ehealth.platform.identity.PermissionService;
import co.ehealth.platform.identity.User;
import co.ehealth.platform.identity.UserRepository;
import co.ehealth.platform.pharmacy.purchasing.PurchaseOrder.Person;
import co.ehealth.platform.pharmacy.stock.PharmacyValidationException;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

// Pharmacy > Ordering and Receiving > Purchase Orders. Reading needs Pharmacy
// view rights; raising, deciding and posting need Pharmacy manage rights, and
// deciding also needs a pharmacist's registration (PurchaseOrderApprovalService).
// Every request is limited to the clinics the person works at (FacilityAccess).
@RestController
@RequestMapping("/api/v1/pharmacy/purchase-orders")
public class PurchaseOrderController {

    private final PurchaseOrderService orderService;
    private final PurchaseOrderApprovalService approvalService;
    private final PurchaseOrderPostService postService;
    private final PurchaseOrderListQuery listQuery;
    private final PurchaseOrderDetailQuery detailQuery;
    private final PurchaseOrderFormQuery formQuery;
    private final PurchaseOrderRepository orderRepository;
    private final FacilityAccess facilityAccess;
    private final PermissionService permissionService;
    private final UserRepository userRepository;

    public PurchaseOrderController(PurchaseOrderService orderService, PurchaseOrderApprovalService approvalService,
                                   PurchaseOrderPostService postService, PurchaseOrderListQuery listQuery,
                                   PurchaseOrderDetailQuery detailQuery, PurchaseOrderFormQuery formQuery,
                                   PurchaseOrderRepository orderRepository, FacilityAccess facilityAccess,
                                   PermissionService permissionService, UserRepository userRepository) {
        this.orderService = orderService;
        this.approvalService = approvalService;
        this.postService = postService;
        this.listQuery = listQuery;
        this.detailQuery = detailQuery;
        this.formQuery = formQuery;
        this.orderRepository = orderRepository;
        this.facilityAccess = facilityAccess;
        this.permissionService = permissionService;
        this.userRepository = userRepository;
    }

    @GetMapping
    public ResponseEntity<PurchaseOrderListQuery.Page> list(@RequestParam(required = false) UUID facilityId,
                                                            @RequestParam(required = false) UUID supplierId,
                                                            @RequestParam(required = false) String status,
                                                            @RequestParam(required = false) OrderType orderType,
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
        PurchaseOrderListQuery.Filters filters = new PurchaseOrderListQuery.Filters(facilityId, supplierId,
                checkedStatus(status), orderType, from, to, q);
        return ResponseEntity.ok(listQuery.list(filters, facilityAccess.facilityIds(principal.userId()), page, size));
    }

    @GetMapping("/form")
    public ResponseEntity<PurchaseOrderFormQuery.FormOptions> form(@RequestParam(required = false) UUID facilityId,
                                                                   @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.VIEW);
        return ResponseEntity.ok(formQuery.options(principal.userId(), facilityId));
    }

    @GetMapping("/form/products")
    public ResponseEntity<PurchaseOrderFormQuery.ProductPage> products(@RequestParam UUID facilityId,
                                                                       @RequestParam(required = false) UUID supplierId,
                                                                       @RequestParam(required = false) OrderType orderType,
                                                                       @RequestParam(required = false) String q,
                                                                       @RequestParam(required = false) UUID group1Id,
                                                                       @RequestParam(required = false) UUID group2Id,
                                                                       @RequestParam(required = false) UUID contractId,
                                                                       @RequestParam(required = false) String atc,
                                                                       @RequestParam(defaultValue = "false") boolean linkedOnly,
                                                                       @RequestParam(defaultValue = "false") boolean belowMinimumOnly,
                                                                       @RequestParam(defaultValue = "0") int page,
                                                                       @RequestParam(defaultValue = "25") int size,
                                                                       @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.VIEW);
        return ResponseEntity.ok(formQuery.products(principal.userId(), new PurchaseOrderFormQuery.ProductFilters(
                facilityId, supplierId, orderType, q, group1Id, group2Id, contractId, atc, linkedOnly,
                belowMinimumOnly), page, size));
    }

    @GetMapping("/previous")
    public ResponseEntity<PurchaseOrderFormQuery.PreviousOrder> previous(@RequestParam UUID facilityId,
                                                                         @RequestParam UUID supplierId,
                                                                         @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.VIEW);
        return formQuery.previous(principal.userId(), facilityId, supplierId).map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    // For the voucher field's "already used" hint as you type; saving checks again.
    @GetMapping("/voucher-check")
    public ResponseEntity<Map<String, Boolean>> voucherCheck(@RequestParam String voucher,
                                                             @RequestParam(required = false) UUID excludeOrderId) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.VIEW);
        String clean = PurchaseOrderRules.voucher(voucher);
        return ResponseEntity.ok(Map.of("available", clean == null || !orderRepository.voucherTaken(clean, excludeOrderId)));
    }

    @GetMapping("/{id}")
    public ResponseEntity<PurchaseOrderDetailQuery.Detail> get(@PathVariable UUID id,
                                                               @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.VIEW);
        return ResponseEntity.ok(detail(id, principal));
    }

    @PostMapping
    public ResponseEntity<PurchaseOrderDetailQuery.Detail> create(@RequestBody SaveRequest request,
                                                                  @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.MANAGE);
        PurchaseOrder order = orderService.create(request.command(), request.submit(), actor(principal));
        return ResponseEntity.status(HttpStatus.CREATED).body(detail(order.getId(), principal));
    }

    @PutMapping("/{id}")
    public ResponseEntity<PurchaseOrderDetailQuery.Detail> update(@PathVariable UUID id, @RequestBody SaveRequest request,
                                                                  @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.MANAGE);
        orderService.update(id, request.command(), request.submit(), request.version(), actor(principal));
        return ResponseEntity.ok(detail(id, principal));
    }

    @PostMapping("/{id}/submit")
    public ResponseEntity<PurchaseOrderDetailQuery.Detail> submit(@PathVariable UUID id, @RequestBody VersionRequest request,
                                                                  @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.MANAGE);
        orderService.submit(id, request.version(), actor(principal));
        return ResponseEntity.ok(detail(id, principal));
    }

    @PostMapping("/{id}/cancel")
    public ResponseEntity<PurchaseOrderDetailQuery.Detail> cancel(@PathVariable UUID id, @RequestBody ReasonRequest request,
                                                                  @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.MANAGE);
        orderService.cancel(id, request.reason(), request.version(), actor(principal));
        return ResponseEntity.ok(detail(id, principal));
    }

    @PostMapping("/{id}/approve")
    public ResponseEntity<PurchaseOrderDetailQuery.Detail> approve(@PathVariable UUID id, @RequestBody ApproveRequest request,
                                                                   @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.MANAGE);
        approvalService.approve(id, request.voucherNumber(), request.lines(), request.version(), actor(principal));
        return ResponseEntity.ok(detail(id, principal));
    }

    @PostMapping("/{id}/decline")
    public ResponseEntity<PurchaseOrderDetailQuery.Detail> decline(@PathVariable UUID id, @RequestBody ReasonRequest request,
                                                                   @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.MANAGE);
        approvalService.decline(id, request.reason(), request.version(), actor(principal));
        return ResponseEntity.ok(detail(id, principal));
    }

    @PostMapping("/{id}/post")
    public ResponseEntity<PurchaseOrderDetailQuery.Detail> post(@PathVariable UUID id, @RequestBody PostRequest request,
                                                                @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.MANAGE);
        postService.post(id, Boolean.TRUE.equals(request.emailSupplier()), request.version(), actor(principal));
        return ResponseEntity.ok(detail(id, principal));
    }

    public record LineRequest(UUID productId, Integer packs, String aboveMaxReason) {
    }

    public record SaveRequest(UUID requestId, UUID facilityId, UUID supplierId, OrderType orderType, UUID costCentreId,
                              String voucherNumber, LocalDate expectedDelivery, BigDecimal charges, String notes,
                              List<LineRequest> lines, boolean submit, Long version) {

        PurchaseOrderService.SaveCommand command() {
            List<PurchaseOrderService.LineCommand> lineCommands = lines == null ? List.of() : lines.stream()
                    .map(l -> l == null ? null : new PurchaseOrderService.LineCommand(l.productId(), l.packs(),
                            l.aboveMaxReason()))
                    .toList();
            return new PurchaseOrderService.SaveCommand(requestId, facilityId, supplierId, orderType, costCentreId,
                    voucherNumber, expectedDelivery, charges, notes, lineCommands);
        }
    }

    public record VersionRequest(Long version) {
    }

    public record ReasonRequest(String reason, Long version) {
    }

    public record ApproveRequest(String voucherNumber, List<PurchaseOrderApprovalService.LineDecision> lines,
                                 Long version) {
    }

    public record PostRequest(Boolean emailSupplier, Long version) {
    }

    private static String checkedStatus(String status) {
        if (status == null || status.isBlank() || "ALL".equals(status)
                || PurchaseOrderListQuery.AWAITING_DELIVERY.equals(status) || PurchaseOrderListQuery.OVERDUE.equals(status)
                || PurchaseOrderListQuery.PART_RECEIVED.equals(status)) {
            return status;
        }
        boolean known = Arrays.stream(PurchaseOrderStatus.values()).anyMatch(s -> s.name().equals(status));
        if (!known) {
            throw new PharmacyValidationException("Unknown status \"" + status + "\".");
        }
        return status;
    }

    private PurchaseOrderDetailQuery.Detail detail(UUID id, AuthenticatedPrincipal principal) {
        return detailQuery.detail(id, principal.userId(), permissionService.hasAccess(ModuleCode.PHRM, PermissionLevel.MANAGE));
    }

    private Person actor(AuthenticatedPrincipal principal) {
        User user = userRepository.findById(principal.userId()).orElseThrow();
        return new Person(user.getId(), user.getFirstName() + " " + user.getLastName());
    }
}
