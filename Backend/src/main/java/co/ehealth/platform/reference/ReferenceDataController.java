package co.ehealth.platform.reference;

import co.ehealth.platform.core.security.AuthenticatedPrincipal;
import co.ehealth.platform.core.tenant.ModuleCode;
import co.ehealth.platform.identity.PermissionLevel;
import co.ehealth.platform.identity.PermissionService;
import co.ehealth.platform.reference.AllergyService.AllergyConflict;
import co.ehealth.platform.reference.AllergyService.AllergyImportSummary;
import co.ehealth.platform.reference.AllergyService.AllergyView;
import co.ehealth.platform.reference.GuidelineImportService.ImportSummary;
import co.ehealth.platform.reference.ReferenceDataService.ConditionView;
import co.ehealth.platform.reference.ReferenceDataService.DiagnosisMedicines;
import co.ehealth.platform.reference.ReferenceDataService.DiagnosisView;
import co.ehealth.platform.reference.ReferenceDataService.GuidelineLineView;
import co.ehealth.platform.reference.ReferenceDataService.PageOf;
import co.ehealth.platform.reference.ReferenceDataService.ProductView;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;

// System Settings -> ICD-10 (Add Conditions, Link Medicine) and Allergies.
// /api/v1/admin/** is for organisation admins only (SecurityConfig); the
// /api/v1/reference/** reads are what clinicians' screens (Generate
// Prescription) use.
@RestController
public class ReferenceDataController {

    private final ReferenceDataService service;
    private final GuidelineImportService guidelineImport;
    private final AllergyService allergies;
    private final PermissionService permissions;

    public ReferenceDataController(ReferenceDataService service, GuidelineImportService guidelineImport,
                                   AllergyService allergies, PermissionService permissions) {
        this.service = service;
        this.guidelineImport = guidelineImport;
        this.allergies = allergies;
        this.permissions = permissions;
    }

    // ---- Conditions ----------------------------------------------------------

    public record ConditionRequest(String name, Boolean active) {
    }

    @GetMapping("/api/v1/admin/icd10/conditions")
    public PageOf<ConditionView> conditions(@RequestParam(required = false) String q, @RequestParam(required = false) Integer page,
                                            @RequestParam(required = false) Integer size) {
        return service.conditions(q, page, size);
    }

    @GetMapping("/api/v1/admin/icd10/conditions/options")
    public List<ConditionView> conditionOptions() {
        return service.activeConditions();
    }

    @PostMapping("/api/v1/admin/icd10/conditions")
    public ResponseEntity<ConditionView> createCondition(@RequestBody ConditionRequest body,
                                                         @AuthenticationPrincipal AuthenticatedPrincipal staff) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.createCondition(body.name(), staff.userId()));
    }

    @PatchMapping("/api/v1/admin/icd10/conditions/{id}")
    public ConditionView updateCondition(@PathVariable UUID id, @RequestBody ConditionRequest body,
                                         @AuthenticationPrincipal AuthenticatedPrincipal staff) {
        return service.updateCondition(id, body.name(), body.active(), staff.userId());
    }

    // ---- Diagnoses and their medicines -----------------------------------------

    public record DiagnosisRequest(UUID conditionId, String name, String code, Boolean active) {
    }

    @GetMapping("/api/v1/admin/icd10/diagnoses")
    public PageOf<DiagnosisView> diagnoses(@RequestParam(required = false) String q, @RequestParam(required = false) UUID conditionId,
                                           @RequestParam(required = false) String filter, @RequestParam(required = false) Integer page,
                                           @RequestParam(required = false) Integer size) {
        return service.diagnoses(q, conditionId, filter, page, size);
    }

    @PostMapping("/api/v1/admin/icd10/diagnoses")
    public ResponseEntity<DiagnosisView> createDiagnosis(@RequestBody DiagnosisRequest body,
                                                         @AuthenticationPrincipal AuthenticatedPrincipal staff) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(service.createDiagnosis(body.conditionId(), body.name(), body.code(), staff.userId()));
    }

    @PatchMapping("/api/v1/admin/icd10/diagnoses/{id}")
    public DiagnosisView updateDiagnosis(@PathVariable UUID id, @RequestBody DiagnosisRequest body,
                                         @AuthenticationPrincipal AuthenticatedPrincipal staff) {
        return service.updateDiagnosis(id, body.conditionId(), body.name(), body.code(), body.active(), staff.userId());
    }

    @GetMapping("/api/v1/admin/icd10/diagnoses/{id}/medicines")
    public DiagnosisMedicines medicines(@PathVariable UUID id) {
        return service.medicines(id);
    }

    public record LinkRequest(UUID productId) {
    }

    @PostMapping("/api/v1/admin/icd10/diagnoses/{id}/medicines")
    public DiagnosisMedicines link(@PathVariable UUID id, @RequestBody LinkRequest body,
                                   @AuthenticationPrincipal AuthenticatedPrincipal staff) {
        if (body.productId() == null) {
            throw new ReferenceDataException("Choose a product from the catalogue.");
        }
        return service.link(id, body.productId(), staff.userId());
    }

    @DeleteMapping("/api/v1/admin/icd10/diagnoses/{id}/medicines/{productId}")
    public DiagnosisMedicines unlink(@PathVariable UUID id, @PathVariable UUID productId,
                                     @AuthenticationPrincipal AuthenticatedPrincipal staff) {
        return service.unlink(id, productId, staff.userId());
    }

    @GetMapping("/api/v1/admin/icd10/products")
    public List<ProductView> products(@RequestParam(required = false) String q) {
        return service.searchProducts(q);
    }

    // ---- The treatment guideline import and its review list ---------------------

    @PostMapping(value = "/api/v1/admin/icd10/guideline-import", consumes = "multipart/form-data")
    public ImportSummary importGuideline(@RequestPart("file") MultipartFile file,
                                         @AuthenticationPrincipal AuthenticatedPrincipal staff) throws IOException {
        return guidelineImport.importFile(file.getOriginalFilename(), bytes(file), staff.userId());
    }

    @GetMapping("/api/v1/admin/icd10/guideline-lines")
    public PageOf<GuidelineLineView> guidelineLines(@RequestParam(required = false) String status,
                                                    @RequestParam(required = false) String q,
                                                    @RequestParam(required = false) Integer page,
                                                    @RequestParam(required = false) Integer size) {
        return service.guidelineLines(status, q, page, size);
    }

    @GetMapping("/api/v1/admin/icd10/guideline-summary")
    public Map<String, Object> guidelineSummary() {
        return Map.of("counts", service.guidelineCounts(), "imports", guidelineImport.history("STG"));
    }

    // sameText: apply it to every open line naming the same medicine the same way.
    public record ResolveRequest(String action, UUID productId, Boolean sameText) {
    }

    @PostMapping("/api/v1/admin/icd10/guideline-lines/{id}/resolve")
    public Map<String, Object> resolve(@PathVariable UUID id, @RequestBody ResolveRequest body,
                                       @AuthenticationPrincipal AuthenticatedPrincipal staff) {
        if (Boolean.TRUE.equals(body.sameText()) && !"REOPEN".equals(body.action())) {
            int lines = service.resolveAllLike(id, body.action(), body.productId(), staff.userId());
            return Map.of("lines", lines, "line", service.guidelineLine(id));
        }
        return Map.of("lines", 1, "line", service.resolve(id, body.action(), body.productId(), staff.userId()));
    }

    // ---- Allergies ----------------------------------------------------------------

    public record AllergyRequest(String code, String name, Boolean active) {
    }

    @GetMapping("/api/v1/admin/allergies")
    public PageOf<AllergyView> allergyList(@RequestParam(required = false) String q, @RequestParam(required = false) Integer page,
                                           @RequestParam(required = false) Integer size) {
        return allergies.list(q, false, page, size);
    }

    @PostMapping("/api/v1/admin/allergies")
    public ResponseEntity<AllergyView> createAllergy(@RequestBody AllergyRequest body,
                                                     @AuthenticationPrincipal AuthenticatedPrincipal staff) {
        return ResponseEntity.status(HttpStatus.CREATED).body(allergies.create(body.code(), body.name(), staff.userId()));
    }

    @PatchMapping("/api/v1/admin/allergies/{id}")
    public AllergyView updateAllergy(@PathVariable UUID id, @RequestBody AllergyRequest body,
                                     @AuthenticationPrincipal AuthenticatedPrincipal staff) {
        return allergies.update(id, body.code(), body.name(), body.active(), staff.userId());
    }

    @GetMapping("/api/v1/admin/allergies/{id}/medicines")
    public List<ProductView> allergyMedicines(@PathVariable UUID id) {
        return allergies.medicines(id);
    }

    @PostMapping(value = "/api/v1/admin/allergies/import", consumes = "multipart/form-data")
    public AllergyImportSummary importAllergies(@RequestPart("file") MultipartFile file,
                                                @AuthenticationPrincipal AuthenticatedPrincipal staff) throws IOException {
        return allergies.importFile(file.getOriginalFilename(), bytes(file), staff.userId());
    }

    @GetMapping("/api/v1/admin/allergies/imports")
    public List<GuidelineImportService.ImportRecord> allergyImports() {
        return guidelineImport.history("ALLERGIES");
    }

    // ---- For clinicians (Generate Prescription) -------------------------------------

    @GetMapping("/api/v1/reference/diagnoses/{id}/medicines")
    public List<ProductView> medicinesForPrescribing(@PathVariable UUID id) {
        permissions.requireAccess(ModuleCode.RECQ, PermissionLevel.VIEW);
        return service.medicinesForPrescribing(id);
    }

    @GetMapping("/api/v1/reference/allergies")
    public PageOf<AllergyView> searchAllergies(@RequestParam(required = false) String q, @RequestParam(required = false) Integer page,
                                               @RequestParam(required = false) Integer size) {
        permissions.requireAccess(ModuleCode.RECQ, PermissionLevel.VIEW);
        return allergies.list(q, true, page, size);
    }

    public record ConflictRequest(List<UUID> allergyIds, List<UUID> productIds) {
    }

    @PostMapping("/api/v1/reference/allergies/conflicts")
    public List<AllergyConflict> conflicts(@RequestBody ConflictRequest body) {
        permissions.requireAccess(ModuleCode.RECQ, PermissionLevel.VIEW);
        return allergies.conflicts(body.allergyIds(), body.productIds());
    }

    private static byte[] bytes(MultipartFile file) throws IOException {
        if (file == null || file.isEmpty()) {
            throw new ReferenceDataException("Choose a file to import.");
        }
        return SpreadsheetReader.readAll(file.getInputStream());
    }
}
