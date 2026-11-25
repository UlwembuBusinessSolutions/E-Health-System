package co.ehealth.platform.pharmacy.prescribing;

import co.ehealth.platform.core.security.AuthenticatedPrincipal;
import co.ehealth.platform.core.tenant.ModuleCode;
import co.ehealth.platform.identity.PermissionLevel;
import co.ehealth.platform.identity.PermissionService;
import co.ehealth.platform.identity.User;
import co.ehealth.platform.identity.UserRepository;
import co.ehealth.platform.pharmacy.prescribing.PrescribingStockService.SearchResult;
import co.ehealth.platform.pharmacy.stock.PharmacyValidationException;
import co.ehealth.platform.visit.VisitService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

// What the prescriber's medicine picker reads: the products of the pharmacy
// that dispenses for the patient's clinic, with how much of each can be
// handed over right now. The clinic is the visit's (visitId), else
// facilityId, else the prescriber's own. Read-only, so PHRM:VIEW is enough; the
// stock check that actually protects the prescription runs again on the
// server when it is signed.
@RestController
@RequestMapping("/api/v1/prescribing")
public class PrescribingController {

    private final PrescribingStockService stockService;
    private final PermissionService permissionService;
    private final UserRepository userRepository;
    private final VisitService visitService;

    public PrescribingController(PrescribingStockService stockService, PermissionService permissionService,
                                 UserRepository userRepository, VisitService visitService) {
        this.stockService = stockService;
        this.permissionService = permissionService;
        this.userRepository = userRepository;
        this.visitService = visitService;
    }

    @GetMapping("/medicines")
    public ResponseEntity<SearchResult> search(@RequestParam(required = false, defaultValue = "") String q,
                                               @RequestParam(required = false) UUID visitId,
                                               @RequestParam(required = false) UUID facilityId,
                                               @AuthenticationPrincipal AuthenticatedPrincipal principal) {
        permissionService.requireAccess(ModuleCode.PHRM, PermissionLevel.VIEW);
        UUID clinic = visitId != null ? visitService.get(visitId).getFacilityId()
                : facilityId != null ? facilityId
                : userRepository.findById(principal.userId()).map(User::getFacilityId).orElse(null);
        if (clinic == null) {
            throw new PharmacyValidationException("Choose the clinic the patient is at to see its stock.");
        }
        return ResponseEntity.ok(stockService.search(q, clinic));
    }
}
