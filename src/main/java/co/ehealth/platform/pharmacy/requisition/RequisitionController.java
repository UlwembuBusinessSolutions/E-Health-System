package co.ehealth.platform.pharmacy.requisition;

import co.ehealth.platform.core.security.AuthenticatedPrincipal;
import co.ehealth.platform.core.tenant.ModuleCode;
import co.ehealth.platform.identity.PermissionLevel;
import co.ehealth.platform.identity.PermissionService;
import co.ehealth.platform.identity.User;
import co.ehealth.platform.identity.UserRepository;
import co.ehealth.platform.pharmacy.demander.CostCentreRepository;
import co.ehealth.platform.pharmacy.demander.CostCentre;
import co.ehealth.platform.pharmacy.requisition.Requisition.Person;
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

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

// Pharmacy > Ordering & Receiving > Requisitions. Anyone with Pharmacy view
// rights can raise and follow requisitions; deciding, issuing and closing need
// Pharmacy manage rights (and, for some demanders, a pharmacist's licence:
// RequisitionApprovalService).
@RestController
@RequestMapping("/api/v1/pharmacy")
public class RequisitionController {

    private final RequisitionService requisitionService;
    private final RequisitionApprovalService approvalService;
    private final RequisitionIssueService issueService;
    private final RequisitionListQuery listQuery;
    private final RequisitionDetailQuery detailQuery;
    private final RequisitionFormQuery formQuery;
    private final RequisitionIssuePlanner issuePlanner;
    private final CostCentreUsage costCentreUsage;
    private final CostCentreRepository costCentreRepository;
    private final PermissionService permissionService;
    private final UserRepository userRepository;

    public RequisitionController(RequisitionService requisitionService, RequisitionApprovalService approvalService,
                                 RequisitionIssueService issueService, RequisitionListQuery listQuery,
                                 RequisitionDetailQuery detailQuery, RequisitionFormQuery formQuery,
                                 RequisitionIssuePlanner issuePlanner, CostCentreUsage costCentreUsage,
                                 CostCentreRepository costCentreRepository, PermissionService permissionService,
                                 UserRepository userRepository) {
        this.requisitionService = requisitionService;
        this.approvalService = approvalService;
        this.issueService = issueService;
        this.listQuery = listQuery;
        this.detailQuery = detailQuery;
        this.formQuery = formQuery;
        this.issuePlanner = issuePlanner;
        this.costCentreUsage = costCentreUsage;
        this.costCentreRepository = costCentreRepository;
        this.permissionService = permissionService;
        this.userRepository = userRepository;
    }

    @GetMapping("/requisitions")
    public ResponseEntity<RequisitionListQuery.Page> list(@RequestParam(required = false) UUID facilityId,
                                                          @RequestParam(required = false) UUID demanderId,
                                                          @RequestParam(required = false) RequisitionStatus status,
                                                          @RequestParam(defaultValue = "all") String view,
                                                          @RequestParam(required = false) LocalDate from,
                                                          @RequestParam(required = false) LocalDate to,
                                                          @RequestParam(required = false) String q,
                                                          @RequestParam(defaultValue = "0") int page,
                                                          @RequestParam(defaultValue = "25") int size,
                                                          @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.VIEW);
        RequisitionListQuery.View listView = switch (view) {
            case "review" -> RequisitionListQuery.View.REVIEW;
            case "issue" -> RequisitionListQuery.View.ISSUE;
            case "mine" -> RequisitionListQuery.View.MINE;
            default -> RequisitionListQuery.View.ALL;
        };
        return ResponseEntity.ok(listQuery.list(new RequisitionListQuery.Filters(facilityId, demanderId, status,
                listView, from, to, q), principal.userId(), page, size));
    }

    @GetMapping("/requisitions/form")
    public ResponseEntity<RequisitionFormQuery.FormOptions> formOptions(@RequestParam UUID demanderId) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.VIEW);
        return ResponseEntity.ok(formQuery.options(demanderId));
    }

    @GetMapping("/requisitions/form/products")
    public ResponseEntity<List<RequisitionFormQuery.FormProduct>> searchProducts(@RequestParam UUID demanderId,
                                                                                 @RequestParam(required = false) String q) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.VIEW);
        return ResponseEntity.ok(formQuery.search(demanderId, q));
    }

    @GetMapping("/requisitions/{id}")
    public ResponseEntity<RequisitionDetailQuery.Detail> get(@PathVariable UUID id,
                                                             @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.VIEW);
        return ResponseEntity.ok(detail(id, principal));
    }

    @GetMapping("/requisitions/{id}/issue-plan")
    public ResponseEntity<RequisitionIssuePlanner.IssuePlan> issuePlan(@PathVariable UUID id) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.MANAGE);
        return ResponseEntity.ok(issuePlanner.plan(id));
    }

    @PostMapping("/requisitions")
    public ResponseEntity<RequisitionDetailQuery.Detail> create(@RequestBody SaveRequest request,
                                                                @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.VIEW);
        Requisition saved = requisitionService.create(request.input(), request.submit(), actor(principal));
        return ResponseEntity.status(HttpStatus.CREATED).body(detail(saved.getId(), principal));
    }

    @PutMapping("/requisitions/{id}")
    public ResponseEntity<RequisitionDetailQuery.Detail> update(@PathVariable UUID id, @RequestBody SaveRequest request,
                                                                @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.VIEW);
        requisitionService.update(id, request.input(), request.submit(), request.version(), actor(principal));
        return ResponseEntity.ok(detail(id, principal));
    }

    @PostMapping("/requisitions/{id}/cancel")
    public ResponseEntity<RequisitionDetailQuery.Detail> cancel(@PathVariable UUID id,
                                                                @RequestBody VersionRequest request,
                                                                @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.VIEW);
        requisitionService.cancel(id, request.version(), actor(principal));
        return ResponseEntity.ok(detail(id, principal));
    }

    @PostMapping("/requisitions/{id}/approve")
    public ResponseEntity<RequisitionDetailQuery.Detail> approve(@PathVariable UUID id,
                                                                 @RequestBody ApproveRequest request,
                                                                 @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.MANAGE);
        approvalService.approve(id, request.lines(), request.version(), actor(principal));
        return ResponseEntity.ok(detail(id, principal));
    }

    @PostMapping("/requisitions/{id}/decline")
    public ResponseEntity<RequisitionDetailQuery.Detail> decline(@PathVariable UUID id,
                                                                 @RequestBody ReasonRequest request,
                                                                 @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.MANAGE);
        approvalService.decline(id, request.reason(), request.version(), actor(principal));
        return ResponseEntity.ok(detail(id, principal));
    }

    @PostMapping("/requisitions/{id}/issues")
    public ResponseEntity<IssueResponse> issue(@PathVariable UUID id,
                                               @RequestBody RequisitionIssueService.IssueCommand request,
                                               @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.MANAGE);
        RequisitionIssueService.IssueResult result = issueService.issue(id, request, actor(principal));
        return ResponseEntity.status(HttpStatus.CREATED).body(new IssueResponse(result.issue().getId(),
                result.issue().getNumber(), detail(id, principal)));
    }

    @PostMapping("/requisitions/{id}/close")
    public ResponseEntity<RequisitionDetailQuery.Detail> close(@PathVariable UUID id, @RequestBody ReasonRequest request,
                                                               @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.MANAGE);
        issueService.closeRemaining(id, request.reason(), request.version(), actor(principal));
        return ResponseEntity.ok(detail(id, principal));
    }

    // Tshwane's Usage and Remaining columns on the accounts list.
    @GetMapping("/cost-centres/usage")
    public ResponseEntity<Map<UUID, CostCentreUsage.Usage>> costCentreUsage(@RequestParam(required = false) UUID facilityId) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.VIEW);
        List<CostCentre> accounts = facilityId == null ? costCentreRepository.findAll()
                : costCentreRepository.findByFacilityIdOrderByAccountNumberAsc(facilityId);
        return ResponseEntity.ok(costCentreUsage.forCostCentres(accounts.stream().map(CostCentre::getId).toList()));
    }

    private RequisitionDetailQuery.Detail detail(UUID id, AuthenticatedPrincipal principal) {
        return detailQuery.detail(id, principal.userId(),
                permissionService.hasAccess(ModuleCode.PHRM, PermissionLevel.MANAGE));
    }

    private Person actor(AuthenticatedPrincipal principal) {
        User user = userRepository.findById(principal.userId()).orElseThrow();
        return new Person(user.getId(), user.getFirstName() + " " + user.getLastName());
    }

    public record SaveRequest(UUID demanderId, RequisitionPriority priority, LocalDate requiredBy,
                              String offScheduleReason, List<RequisitionInput.LineInput> lines, boolean submit,
                              Long version) {
        RequisitionInput input() {
            return new RequisitionInput(demanderId, priority, requiredBy, offScheduleReason, lines);
        }
    }

    public record VersionRequest(Long version) {
    }

    public record ApproveRequest(List<RequisitionApprovalService.LineDecision> lines, Long version) {
    }

    public record ReasonRequest(String reason, Long version) {
    }

    public record IssueResponse(UUID issueId, String issueNumber, RequisitionDetailQuery.Detail requisition) {
    }
}
