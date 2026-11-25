package co.ehealth.platform.pharmacy.catalogue;

import co.ehealth.platform.core.security.AuthenticatedPrincipal;
import co.ehealth.platform.core.tenant.ModuleCode;
import co.ehealth.platform.identity.PermissionLevel;
import co.ehealth.platform.identity.PermissionService;
import co.ehealth.platform.identity.User;
import co.ehealth.platform.identity.UserRepository;
import co.ehealth.platform.pharmacy.catalogue.CatalogueList.AttributeField;
import co.ehealth.platform.pharmacy.catalogue.MasterListImportService.ImportResult;
import co.ehealth.platform.pharmacy.catalogue.ProductCatalogueService.ProductInput;
import co.ehealth.platform.pharmacy.catalogue.ProductCatalogueService.ProductView;
import co.ehealth.platform.pharmacy.catalogue.ProductCatalogueService.StockingDetails;
import co.ehealth.platform.pharmacy.stock.StockBaseUnit;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

// Pharmacy -> Product Catalogue. Reading needs the pharmacy module; changing
// a product, a clinic's stock profile or a dropdown list needs to manage it.
@RestController
@RequestMapping("/api/v1/pharmacy/catalogue")
public class ProductCatalogueController {

    private final ProductCatalogueService catalogueService;
    private final CatalogueLookupService lookupService;
    private final CatalogueListQuery listQuery;
    private final MasterListImportService importService;
    private final PermissionService permissionService;
    private final UserRepository userRepository;

    public ProductCatalogueController(ProductCatalogueService catalogueService, CatalogueLookupService lookupService,
                                      CatalogueListQuery listQuery, MasterListImportService importService,
                                      PermissionService permissionService, UserRepository userRepository) {
        this.catalogueService = catalogueService;
        this.lookupService = lookupService;
        this.listQuery = listQuery;
        this.importService = importService;
        this.permissionService = permissionService;
        this.userRepository = userRepository;
    }

    // Every dropdown list in one answer, so all the selects on a screen stay
    // in step and one refetch updates them all.
    @GetMapping("/lookups")
    public ResponseEntity<Map<String, Object>> lookups() {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.VIEW);
        List<CatalogueLookup> all = lookupService.all();
        List<LookupListResponse> lists = Arrays.stream(CatalogueList.values())
                .map(list -> new LookupListResponse(list, list.title(), list.attributeFields(), all.stream()
                        .filter(lookup -> lookup.getList() == list)
                        .sorted(Comparator.comparingInt(CatalogueLookup::getSortOrder)
                                .thenComparing(CatalogueLookup::getLabel, String.CASE_INSENSITIVE_ORDER))
                        .map(LookupResponse::from).toList()))
                .toList();
        return ResponseEntity.ok(Map.of("lists", lists, "atcCodes", listQuery.atcCodes()));
    }

    @PostMapping("/lookups/{list}")
    public ResponseEntity<LookupResponse> addLookup(@PathVariable CatalogueList list,
                                                    @Valid @RequestBody LookupRequest request,
                                                    @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.MANAGE);
        return ResponseEntity.status(HttpStatus.CREATED).body(LookupResponse.from(lookupService.add(list,
                request.code(), request.label(), request.description(), request.attributes(), principal.userId())));
    }

    @PatchMapping("/lookups/items/{id}")
    public ResponseEntity<LookupResponse> updateLookup(@PathVariable UUID id,
                                                       @Valid @RequestBody LookupRequest request,
                                                       @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.MANAGE);
        return ResponseEntity.ok(LookupResponse.from(lookupService.update(id, request.code(), request.label(),
                request.description(), request.attributes(), request.active() == null || request.active(),
                principal.userId())));
    }

    @GetMapping("/products")
    public ResponseEntity<CatalogueListQuery.Result> list(
            @RequestParam UUID facilityId,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) Boolean active,
            @RequestParam(required = false) UUID categoryId,
            @RequestParam(required = false) UUID group1Id,
            @RequestParam(required = false) UUID group2Id,
            @RequestParam(required = false) UUID contractId,
            @RequestParam(required = false) UUID binLocationId,
            @RequestParam(required = false) OrderType orderType,
            @RequestParam(required = false) VenClass ven,
            @RequestParam(required = false) Boolean stocked,
            @RequestParam(required = false) Boolean dispensingReady,
            @RequestParam(required = false) CatalogueListQuery.StockLevel stock,
            @RequestParam(required = false, defaultValue = "0") int page,
            @RequestParam(required = false, defaultValue = "20") int size) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.VIEW);
        return ResponseEntity.ok(listQuery.find(new CatalogueListQuery.Filter(facilityId, q, active, categoryId,
                group1Id, group2Id, contractId, binLocationId, orderType, ven, stocked, dispensingReady, stock), page,
                size));
    }

    // Asked while the ICN is being typed, so a duplicate shows before Save.
    @GetMapping("/products/code-check")
    public ResponseEntity<Map<String, Boolean>> codeCheck(@RequestParam String icn,
                                                          @RequestParam(required = false) UUID exceptId) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.VIEW);
        return ResponseEntity.ok(Map.of("taken", catalogueService.icnTaken(icn, exceptId)));
    }

    @GetMapping("/products/{id}")
    public ResponseEntity<ProductView> get(@PathVariable UUID id,
                                           @RequestParam(required = false) UUID facilityId) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.VIEW);
        return ResponseEntity.ok(catalogueService.get(id, facilityId));
    }

    // Tshwane's Change Log tab: the product's audit trail.
    @GetMapping("/products/{id}/changes")
    public ResponseEntity<List<CatalogueListQuery.Change>> changes(@PathVariable UUID id) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.VIEW);
        return ResponseEntity.ok(listQuery.changes(id));
    }

    @PostMapping("/products")
    public ResponseEntity<ProductView> create(@Valid @RequestBody ProductRequest request,
                                              @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.MANAGE);
        User actor = currentUser(principal);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(catalogueService.create(request.input(), actor.getId(), actorName(actor)));
    }

    @PutMapping("/products/{id}")
    public ResponseEntity<ProductView> update(@PathVariable UUID id, @Valid @RequestBody ProductRequest request,
                                              @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.MANAGE);
        User actor = currentUser(principal);
        return ResponseEntity.ok(catalogueService.update(id, request.input(), actor.getId(), actorName(actor)));
    }

    // The list's per-clinic switch. Switching on may bring the minimum,
    // maximum, bin and Group 1 that Tshwane asks for first.
    @PutMapping("/products/{id}/stocking")
    public ResponseEntity<ProductView> setStocked(@PathVariable UUID id, @Valid @RequestBody StockingRequest request,
                                                  @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.MANAGE);
        User actor = currentUser(principal);
        return ResponseEntity.ok(catalogueService.setStocked(id, request.facilityId(), request.stocked(),
                new StockingDetails(request.minimum(), request.maximum(), request.binLocationId(),
                        request.group1Id()), actor.getId(), actorName(actor)));
    }

    @PostMapping("/import")
    public ResponseEntity<ImportResult> importMasterList(@Valid @RequestBody ImportRequest request,
                                                         @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.MANAGE);
        User actor = currentUser(principal);
        return ResponseEntity.ok(importService.importRows(request.facilityId(), request.rows(), request.rowNumbers(),
                actor.getId(), actorName(actor)));
    }

    private User currentUser(AuthenticatedPrincipal principal) {
        return userRepository.findById(principal.userId()).orElseThrow();
    }

    private static String actorName(User user) {
        return user.getFirstName() + " " + user.getLastName();
    }

    public record LookupRequest(@Size(max = 60) String code, @NotBlank @Size(max = 200) String label,
                                @Size(max = 300) String description, Map<String, String> attributes,
                                Boolean active) {
    }

    public record LookupResponse(UUID id, String code, String label, String description, boolean active,
                                 Map<String, String> attributes) {
        static LookupResponse from(CatalogueLookup lookup) {
            return new LookupResponse(lookup.getId(), lookup.getCode(), lookup.getLabel(), lookup.getDescription(),
                    lookup.isActive(), lookup.getAttributes());
        }
    }

    public record LookupListResponse(CatalogueList code, String title, List<AttributeField> attributeFields,
                                     List<LookupResponse> items) {
    }

    public record ProductRequest(@NotBlank @Size(max = 50) String icn, @NotBlank @Size(max = 200) String description,
                                 @Size(max = 64) String barcode, StockBaseUnit stockUnit, Boolean active,
                                 @NotNull @Valid CatalogueFields catalogue, UUID facilityId,
                                 @Valid StockProfileFields stockProfile, Integer version) {

        ProductInput input() {
            return new ProductInput(icn, description, barcode, stockUnit, active == null || active, catalogue,
                    facilityId, stockProfile, version);
        }
    }

    public record StockingRequest(@NotNull UUID facilityId, boolean stocked, @PositiveOrZero Integer minimum,
                                  @PositiveOrZero Integer maximum, UUID binLocationId, UUID group1Id) {
    }

    public record ImportRequest(@NotNull UUID facilityId, @NotNull List<Map<String, String>> rows,
                                List<Integer> rowNumbers) {
    }
}
