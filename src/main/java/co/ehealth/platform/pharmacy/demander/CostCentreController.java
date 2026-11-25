package co.ehealth.platform.pharmacy.demander;

import co.ehealth.platform.core.security.AuthenticatedPrincipal;
import co.ehealth.platform.core.tenant.ModuleCode;
import co.ehealth.platform.facility.Facility;
import co.ehealth.platform.facility.FacilityRepository;
import co.ehealth.platform.identity.PermissionLevel;
import co.ehealth.platform.identity.PermissionService;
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
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

// Tshwane's Settings > Accounts & Cost Centres: the clinics' cost centre
// accounts and each clinic's "requires a cost centre" switch. PHRM:VIEW
// reads, PHRM:MANAGE writes.
@RestController
@RequestMapping("/api/v1/pharmacy/cost-centres")
public class CostCentreController {

    private final CostCentreService service;
    private final FacilityRepository facilityRepository;
    private final PermissionService permissionService;

    public CostCentreController(CostCentreService service, FacilityRepository facilityRepository,
                                PermissionService permissionService) {
        this.service = service;
        this.facilityRepository = facilityRepository;
        this.permissionService = permissionService;
    }

    /** One clinic's accounts, or all clinics' when facilityId is left out. */
    @GetMapping
    public ResponseEntity<List<CostCentreResponse>> list(@RequestParam(required = false) UUID facilityId) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.VIEW);
        Map<UUID, String> clinics = facilityRepository.findAll().stream()
                .collect(Collectors.toMap(Facility::getId, Facility::getName));
        return ResponseEntity.ok(service.list(facilityId).stream()
                .map(c -> CostCentreResponse.from(c, clinics.get(c.getFacilityId()))).toList());
    }

    @PostMapping
    public ResponseEntity<CostCentreResponse> add(@RequestBody CostCentreRequest request,
                                                  @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.MANAGE);
        CostCentre saved = service.add(request.facilityId(), request.details(), principal.userId());
        return ResponseEntity.status(HttpStatus.CREATED).body(CostCentreResponse.from(saved, clinicName(saved)));
    }

    @PutMapping("/{id}")
    public ResponseEntity<CostCentreResponse> update(@PathVariable UUID id, @RequestBody CostCentreRequest request,
                                                     @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.MANAGE);
        CostCentre saved = service.update(id, request.details(), request.active() == null || request.active(),
                principal.userId());
        return ResponseEntity.ok(CostCentreResponse.from(saved, clinicName(saved)));
    }

    @GetMapping("/requirements")
    public ResponseEntity<List<CostCentreService.Requirement>> requirements() {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.VIEW);
        return ResponseEntity.ok(service.requirements());
    }

    @PutMapping("/requirements/{facilityId}")
    public ResponseEntity<CostCentreService.Requirement> setRequirement(@PathVariable UUID facilityId,
                                                                        @RequestBody RequirementRequest request,
                                                                        @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.MANAGE);
        return ResponseEntity.ok(service.setRequirement(facilityId, request.requiresCostCentre(), principal.userId()));
    }

    private String clinicName(CostCentre costCentre) {
        return facilityRepository.findById(costCentre.getFacilityId()).map(Facility::getName).orElse(null);
    }

    public record CostCentreRequest(UUID facilityId, String accountNumber, String name, String accountType,
                                    String financialYear, BigDecimal annualBudget, String subProgramme,
                                    String description, Boolean active) {
        CostCentreDetails details() {
            return new CostCentreDetails(accountNumber, name, accountType, financialYear, annualBudget, subProgramme,
                    description);
        }
    }

    public record RequirementRequest(boolean requiresCostCentre) {
    }

    public record CostCentreResponse(UUID id, UUID facilityId, String clinicName, String accountNumber, String name,
                                     String accountType, String financialYear, BigDecimal annualBudget,
                                     String subProgramme, String description, boolean active) {
        static CostCentreResponse from(CostCentre c, String clinicName) {
            CostCentreDetails d = c.details();
            return new CostCentreResponse(c.getId(), c.getFacilityId(), clinicName, d.accountNumber(), d.name(),
                    d.accountType(), d.financialYear(), d.annualBudget(), d.subProgramme(), d.description(),
                    c.isActive());
        }
    }
}
