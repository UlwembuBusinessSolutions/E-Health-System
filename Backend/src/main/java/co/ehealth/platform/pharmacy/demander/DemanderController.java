package co.ehealth.platform.pharmacy.demander;

import co.ehealth.platform.core.security.AuthenticatedPrincipal;
import co.ehealth.platform.core.tenant.ModuleCode;
import co.ehealth.platform.identity.PermissionLevel;
import co.ehealth.platform.identity.PermissionService;
import co.ehealth.platform.pharmacy.demander.DemanderEnums.Authority;
import co.ehealth.platform.pharmacy.demander.DemanderEnums.RequisitionDay;
import co.ehealth.platform.pharmacy.demander.DemanderEnums.RequisitionFrequency;
import co.ehealth.platform.pharmacy.demander.DemanderEnums.Type;
import co.ehealth.platform.pharmacy.demander.CostCentreController.CostCentreResponse;
import co.ehealth.platform.pharmacy.demander.DemanderEnums.UnitType;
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
import java.time.Instant;
import java.util.List;
import java.util.UUID;

// Pharmacy > Distributors > Demanders (Tshwane's Demanders screens): the
// list, add / view / edit, the clinic's stores, staff and cost centre
// accounts the form chooses from (accounts themselves: CostCentreController),
// and the demander's authorised items with their min / max. PHRM:VIEW reads,
// PHRM:MANAGE writes.
@RestController
@RequestMapping("/api/v1/pharmacy/demanders")
public class DemanderController {

    private final DemanderService demanderService;
    private final DemanderProductService productService;
    private final CostCentreService costCentreService;
    private final DemanderQuery query;
    private final PermissionService permissionService;

    public DemanderController(DemanderService demanderService, DemanderProductService productService,
                              CostCentreService costCentreService, DemanderQuery query,
                              PermissionService permissionService) {
        this.demanderService = demanderService;
        this.productService = productService;
        this.costCentreService = costCentreService;
        this.query = query;
        this.permissionService = permissionService;
    }

    // status: active (default), inactive or all.
    @GetMapping
    public ResponseEntity<List<DemanderQuery.Row>> list(@RequestParam(required = false) UUID clinicId,
                                                        @RequestParam(defaultValue = "active") String status,
                                                        @RequestParam(required = false) String q) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.VIEW);
        Boolean active = switch (status) {
            case "inactive" -> false;
            case "all" -> null;
            default -> true;
        };
        return ResponseEntity.ok(query.list(clinicId, active, q));
    }

    // What the form chooses from at one clinic.
    @GetMapping("/options")
    public ResponseEntity<Options> options(@RequestParam UUID facilityId) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.VIEW);
        String clinic = query.clinicName(facilityId);
        return ResponseEntity.ok(new Options(query.stores(facilityId), query.staff(facilityId),
                costCentreService.list(facilityId).stream().map(c -> CostCentreResponse.from(c, clinic)).toList(),
                costCentreService.requiresCostCentre(facilityId)));
    }

    @GetMapping("/{id}")
    public ResponseEntity<DemanderView> get(@PathVariable UUID id) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.VIEW);
        return ResponseEntity.ok(view(demanderService.get(id)));
    }

    @PostMapping
    public ResponseEntity<DemanderView> create(@RequestBody DemanderRequest request,
                                               @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.MANAGE);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(view(demanderService.create(request.details(), principal.userId())));
    }

    @PutMapping("/{id}")
    public ResponseEntity<DemanderView> update(@PathVariable UUID id, @RequestBody DemanderRequest request,
                                               @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.MANAGE);
        return ResponseEntity.ok(view(demanderService.update(id, request.details(), request.version(),
                principal.userId())));
    }

    @PostMapping("/{id}/active")
    public ResponseEntity<DemanderView> setActive(@PathVariable UUID id, @RequestBody ActiveRequest request,
                                                  @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.MANAGE);
        return ResponseEntity.ok(view(demanderService.setActive(id, request.active(), principal.userId())));
    }

    @GetMapping("/{id}/products")
    public ResponseEntity<List<DemanderQuery.LinkableProduct>> products(@PathVariable UUID id) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.VIEW);
        demanderService.get(id);
        return ResponseEntity.ok(query.products(id));
    }

    @PutMapping("/{id}/products")
    public ResponseEntity<DemanderProductService.Change> changeProducts(@PathVariable UUID id,
                                                                        @RequestBody ProductLinkRequest request,
                                                                        @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.MANAGE);
        return ResponseEntity.ok(productService.change(id, request.link(), request.unlink(), principal.userId()));
    }

    @PutMapping("/{id}/products/{productId}/levels")
    public ResponseEntity<LevelsRequest> setLevels(@PathVariable UUID id, @PathVariable UUID productId,
                                                   @RequestBody LevelsRequest request,
                                                   @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.MANAGE);
        DemanderProduct item = productService.setLevels(id, productId, request.min(), request.max(), principal.userId());
        return ResponseEntity.ok(new LevelsRequest(item.getMinQuantity(), item.getMaxQuantity()));
    }

    @GetMapping("/{id}/products/{productId}/suggestion")
    public ResponseEntity<DemanderQuery.Suggestion> suggestion(@PathVariable UUID id, @PathVariable UUID productId) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.VIEW);
        return ResponseEntity.ok(query.suggestion(demanderService.get(id).getFacilityId(), productId));
    }

    private DemanderView view(Demander demander) {
        DemanderDetails details = demander.details();
        DemanderQuery.Names names = query.names(details);
        CostCentreResponse costCentre = details.costCentreId() == null ? null
                : costCentreService.list(details.facilityId()).stream()
                        .filter(c -> c.getId().equals(details.costCentreId())).findFirst()
                        .map(c -> CostCentreResponse.from(c, names.clinic())).orElse(null);
        long authorised = query.products(demander.getId()).stream().filter(DemanderQuery.LinkableProduct::linked).count();
        return new DemanderView(demander.getId(), demander.getCode(), details, names, costCentre,
                query.staff(details.facilityId()).size(), authorised, demander.isActive(), demander.getVersion(),
                demander.getCreatedAt(), demander.getUpdatedAt());
    }

    public record DemanderRequest(UUID facilityId, UnitType unitType, String name, String description, Type type,
                                  String accountNumber, Authority authority, Integer level, UUID storeLocationId,
                                  Integer bedCount, boolean dispensing, boolean useMax, String contactName,
                                  String phone, String fax, String email, Integer serviceBeds, Integer inPatients,
                                  Integer outPatients, Integer population, Integer pp, Integer lt, UUID costCentreId,
                                  UUID headUserId, List<String> ipRanges, boolean restrictItems, boolean allowUrgent,
                                  boolean requireAuthorisation, boolean transfersBetween, boolean roomStock,
                                  RequisitionFrequency requisitionFrequency, RequisitionDay requisitionDay,
                                  BigDecimal maxRequisitionValue, String notes, Long version) {
        DemanderDetails details() {
            return new DemanderDetails(facilityId, unitType, name, description, type, accountNumber, authority, level,
                    storeLocationId, bedCount, dispensing, useMax, contactName, phone, fax, email, serviceBeds,
                    inPatients, outPatients, population, pp, lt, costCentreId, headUserId, ipRanges, restrictItems,
                    allowUrgent, requireAuthorisation, transfersBetween, roomStock, requisitionFrequency,
                    requisitionDay, maxRequisitionValue, notes);
        }
    }

    public record DemanderView(UUID id, String code, DemanderDetails details, DemanderQuery.Names names,
                               CostCentreResponse costCentre, int staffCount, long authorisedItems, boolean active,
                               long version, Instant createdAt, Instant updatedAt) {
    }

    public record Options(List<DemanderQuery.Option> stores, List<DemanderQuery.StaffOption> staff,
                          List<CostCentreResponse> costCentres, boolean requiresCostCentre) {
    }

    public record ActiveRequest(boolean active) {
    }

    public record ProductLinkRequest(List<UUID> link, List<UUID> unlink) {
    }

    public record LevelsRequest(Integer min, Integer max) {
    }


}
