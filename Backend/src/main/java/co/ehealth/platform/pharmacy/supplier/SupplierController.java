package co.ehealth.platform.pharmacy.supplier;

import co.ehealth.platform.core.security.AuthenticatedPrincipal;
import co.ehealth.platform.core.tenant.ModuleCode;
import co.ehealth.platform.identity.PermissionLevel;
import co.ehealth.platform.identity.PermissionService;
import co.ehealth.platform.pharmacy.reorder.SupplierOrderSummaryService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.data.domain.Page;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

// Pharmacy > Distributors > Suppliers (Tshwane's Supplier screens): the
// list, add / view / edit, contact persons, each clinic's default supplier,
// linked products and the supplier's purchase orders. PHRM:VIEW reads,
// PHRM:MANAGE writes.
@RestController
@RequestMapping("/api/v1/pharmacy/suppliers")
public class SupplierController {

    private final SupplierService supplierService;
    private final SupplierMergeService mergeService;
    private final SupplierProductLinkService productLinkService;
    private final SupplierContactService contactService;
    private final DefaultSupplierService defaultSupplierService;
    private final SupplierQuery supplierQuery;
    private final SupplierOrderSummaryService orderSummaryService;
    private final PermissionService permissionService;

    public SupplierController(SupplierService supplierService, SupplierMergeService mergeService,
                              SupplierProductLinkService productLinkService, SupplierContactService contactService,
                              DefaultSupplierService defaultSupplierService, SupplierQuery supplierQuery,
                              SupplierOrderSummaryService orderSummaryService, PermissionService permissionService) {
        this.supplierService = supplierService;
        this.mergeService = mergeService;
        this.productLinkService = productLinkService;
        this.contactService = contactService;
        this.defaultSupplierService = defaultSupplierService;
        this.supplierQuery = supplierQuery;
        this.orderSummaryService = orderSummaryService;
        this.permissionService = permissionService;
    }

    // clinicId narrows the list to one clinic's suppliers. facilityId is the
    // reorder screen's: with it each supplier also carries what needs
    // ordering there and when it was last ordered from.
    @GetMapping
    public ResponseEntity<Map<String, Object>> list(@RequestParam(required = false) String q,
                                                    @RequestParam(required = false) SupplierStatus status,
                                                    @RequestParam(required = false) UUID clinicId,
                                                    @RequestParam(required = false) UUID facilityId,
                                                    @RequestParam(defaultValue = "0") int page,
                                                    @RequestParam(defaultValue = "50") int size) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.VIEW);
        Page<PharmacySupplier> result = supplierService.search(q, status, clinicId, page, size);
        List<UUID> supplierIds = result.getContent().stream().map(PharmacySupplier::getId).toList();
        Map<UUID, Long> productCounts = supplierService.productCounts(supplierIds);
        Map<UUID, SupplierQuery.ListExtras> extras = supplierQuery.listExtras(supplierIds);
        Map<UUID, SupplierOrderSummaryService.OrderSummary> orderSummaries = facilityId == null ? Map.of()
                : orderSummaryService.summarise(facilityId, supplierIds);
        List<SupplierResponse> items = result.getContent().stream()
                .map(supplier -> SupplierResponse.from(supplier, productCounts.getOrDefault(supplier.getId(), 0L),
                        extras.getOrDefault(supplier.getId(), SupplierQuery.ListExtras.NONE),
                        orderSummaries.get(supplier.getId())))
                .toList();
        return ResponseEntity.ok(Map.of("items", items, "page", result.getNumber(), "size", result.getSize(),
                "totalItems", result.getTotalElements(), "hasMore", result.hasNext()));
    }

    // The live duplicate check of the Add / Edit screens.
    @GetMapping("/availability")
    public ResponseEntity<SupplierService.Availability> availability(
            @RequestParam(required = false) String code, @RequestParam(required = false) String email,
            @RequestParam(required = false) UUID exceptId) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.VIEW);
        return ResponseEntity.ok(supplierService.availability(code, email, exceptId));
    }

    @GetMapping("/{id}")
    public ResponseEntity<SupplierView> get(@PathVariable UUID id) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.VIEW);
        return ResponseEntity.ok(view(supplierService.get(id)));
    }

    @PostMapping
    public ResponseEntity<SupplierView> create(@Valid @RequestBody SupplierRequest request,
                                               @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.MANAGE);
        PharmacySupplier supplier = supplierService.create(request.details(), request.confirmDistinct(),
                principal.userId());
        return ResponseEntity.status(HttpStatus.CREATED).body(view(supplier));
    }

    @PutMapping("/{id}")
    public ResponseEntity<SupplierView> update(@PathVariable UUID id, @Valid @RequestBody SupplierRequest request,
                                               @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.MANAGE);
        PharmacySupplier supplier = supplierService.update(id, request.details(),
                request.active(), request.confirmDistinct(), request.version(), principal.userId());
        return ResponseEntity.ok(view(supplier));
    }

    @PostMapping("/{id}/archive")
    public ResponseEntity<SupplierView> archive(@PathVariable UUID id,
                                                @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.MANAGE);
        return ResponseEntity.ok(view(supplierService.archive(id, principal.userId())));
    }

    @PostMapping("/{id}/reactivate")
    public ResponseEntity<SupplierView> reactivate(@PathVariable UUID id,
                                                   @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.MANAGE);
        return ResponseEntity.ok(view(supplierService.reactivate(id, principal.userId())));
    }

    // Returns the surviving supplier.
    @PostMapping("/{id}/merge")
    public ResponseEntity<SupplierView> merge(@PathVariable UUID id, @Valid @RequestBody MergeSupplierRequest request,
                                              @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.MANAGE);
        return ResponseEntity.ok(view(mergeService.merge(id, request.intoSupplierId(), principal.userId())));
    }

    // Makes the supplier its clinic's default supplier (or facilityId's).
    // Replacing another default answers 409 unless force is set.
    @PostMapping("/{id}/default")
    public ResponseEntity<SupplierView> makeDefault(@PathVariable UUID id, @RequestBody DefaultRequest request,
                                                    @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.MANAGE);
        defaultSupplierService.makeDefault(id, request.facilityId(), request.force(), principal.userId());
        return ResponseEntity.ok(view(supplierService.get(id)));
    }

    @GetMapping("/{id}/contacts")
    public ResponseEntity<List<ContactResponse>> contacts(@PathVariable UUID id) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.VIEW);
        return ResponseEntity.ok(contactService.list(id).stream().map(ContactResponse::from).toList());
    }

    @PostMapping("/{id}/contacts")
    public ResponseEntity<ContactResponse> addContact(@PathVariable UUID id,
                                                      @RequestBody SupplierContactDetails request,
                                                      @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.MANAGE);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ContactResponse.from(contactService.add(id, request, principal.userId())));
    }

    @PutMapping("/{id}/contacts/{contactId}")
    public ResponseEntity<ContactResponse> updateContact(@PathVariable UUID id, @PathVariable UUID contactId,
                                                         @RequestBody SupplierContactDetails request,
                                                         @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.MANAGE);
        return ResponseEntity.ok(ContactResponse.from(contactService.update(id, contactId, request,
                principal.userId())));
    }

    @DeleteMapping("/{id}/contacts/{contactId}")
    public ResponseEntity<Void> removeContact(@PathVariable UUID id, @PathVariable UUID contactId,
                                              @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.MANAGE);
        contactService.remove(id, contactId, principal.userId());
        return ResponseEntity.noContent().build();
    }

    // Every product with whether this supplier supplies it.
    @GetMapping("/{id}/products")
    public ResponseEntity<List<SupplierQuery.LinkableProduct>> products(@PathVariable UUID id) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.VIEW);
        supplierService.get(id);
        return ResponseEntity.ok(supplierQuery.products(id));
    }

    @PutMapping("/{id}/products")
    public ResponseEntity<SupplierProductLinkService.Change> changeProducts(
            @PathVariable UUID id, @RequestBody ProductLinkRequest request,
            @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.MANAGE);
        return ResponseEntity.ok(productLinkService.change(id, request.link(), request.unlink(), principal.userId()));
    }

    @PutMapping("/{id}/products/{productId}")
    public ResponseEntity<Void> linkProduct(@PathVariable UUID id, @PathVariable UUID productId,
                                            @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.MANAGE);
        productLinkService.link(id, productId, principal.userId());
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{id}/products/{productId}")
    public ResponseEntity<Void> unlinkProduct(@PathVariable UUID id, @PathVariable UUID productId,
                                              @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.MANAGE);
        productLinkService.unlink(id, productId, principal.userId());
        return ResponseEntity.noContent().build();
    }

    // The supplier's purchase orders between two dates (inclusive).
    @GetMapping("/{id}/purchase-orders")
    public ResponseEntity<List<SupplierQuery.PurchaseOrderRow>> purchaseOrders(
            @PathVariable UUID id,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.VIEW);
        supplierService.get(id);
        if (to.isBefore(from)) {
            throw new co.ehealth.platform.pharmacy.stock.PharmacyValidationException(
                    "Choose a To date on or after the From date.");
        }
        return ResponseEntity.ok(supplierQuery.purchaseOrders(id, from, to));
    }

    private SupplierView view(PharmacySupplier supplier) {
        SupplierQuery.ListExtras extras = supplierQuery.extras(supplier.getId());
        SupplierQuery.Stats stats = supplierQuery.stats(supplier.getId());
        String mergedIntoName = supplier.getMergedIntoId() == null ? null
                : supplierService.get(supplier.getMergedIntoId()).getName();
        return new SupplierView(supplier.getId(), supplier.details(), extras.clinicName(), supplier.getStatus(),
                supplier.getMergedIntoId(), mergedIntoName, extras.defaultFor(), stats, supplier.getVersion(),
                supplier.getCreatedAt(), supplier.getUpdatedAt());
    }

    // The form as sent by the Add / Edit screens. active is the edit form's
    // status switch; left out, the status stays as it is.
    public record SupplierRequest(UUID facilityId, String name, String shortName, String code, SupplierType type,
                                  String contactName, String phone, String email, String fax,
                                  SupplierDetails.Address generalAddress, SupplierDetails.Address physicalAddress,
                                  SupplierDetails.Address paymentAddress, String bankName, String bankBranch,
                                  String bankAccountNumber, String bankAccountType, boolean ediEnabled, String notes,
                                  Boolean active, boolean confirmDistinct, Long version) {
        SupplierDetails details() {
            return new SupplierDetails(facilityId, name, shortName, code, type, contactName, phone, email, fax,
                    generalAddress, physicalAddress, paymentAddress, bankName, bankBranch, bankAccountNumber,
                    bankAccountType, ediEnabled, notes);
        }
    }

    public record MergeSupplierRequest(@NotNull UUID intoSupplierId) {
    }

    public record DefaultRequest(UUID facilityId, boolean force) {
    }

    public record ProductLinkRequest(List<UUID> link, List<UUID> unlink) {
    }

    public record SupplierView(UUID id, SupplierDetails details, String clinicName, SupplierStatus status,
                               UUID mergedIntoId, String mergedIntoName, List<String> defaultFor,
                               SupplierQuery.Stats stats, long version, Instant createdAt, Instant updatedAt) {
    }

    public record ContactResponse(UUID id, String firstName, String lastName, String initials, String position,
                                  String cellPhone, String email, String phone, String fax) {
        static ContactResponse from(SupplierContact contact) {
            SupplierContactDetails d = contact.details();
            return new ContactResponse(contact.getId(), d.firstName(), d.lastName(), d.initials(), d.position(),
                    d.cellPhone(), d.email(), d.phone(), d.fax());
        }
    }

    // One supplier on a list. toOrderCount and lastOrderedAt are only filled
    // in on the reorder screen's facility-scoped list.
    public record SupplierResponse(UUID id, String name, String code, String shortName, SupplierType type,
                                   UUID facilityId, String clinicName, String contactName, String phone, String email,
                                   SupplierStatus status, UUID mergedIntoId, long productCount, long purchaseOrders,
                                   List<String> defaultFor, Instant createdAt, Integer toOrderCount,
                                   Instant lastOrderedAt) {
        static SupplierResponse from(PharmacySupplier supplier, long productCount, SupplierQuery.ListExtras extras,
                                     SupplierOrderSummaryService.OrderSummary orderSummary) {
            return new SupplierResponse(supplier.getId(), supplier.getName(), supplier.getCode(),
                    supplier.getShortName(), supplier.getType(), supplier.getFacilityId(), extras.clinicName(),
                    supplier.getContactName(), supplier.getPhone(), supplier.getEmail(), supplier.getStatus(),
                    supplier.getMergedIntoId(), productCount, extras.purchaseOrders(), extras.defaultFor(),
                    supplier.getCreatedAt(), orderSummary == null ? null : orderSummary.toOrderCount(),
                    orderSummary == null ? null : orderSummary.lastOrderedAt());
        }
    }
}
