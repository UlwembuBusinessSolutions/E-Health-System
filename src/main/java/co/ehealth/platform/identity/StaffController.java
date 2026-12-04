package co.ehealth.platform.identity;

import co.ehealth.platform.core.security.AuthenticatedPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
public class StaffController {

    private final StaffService staffService;
    private final StaffPhotoService staffPhotoService;
    private final StaffDocumentService staffDocumentService;

    public StaffController(StaffService staffService, StaffPhotoService staffPhotoService,
                            StaffDocumentService staffDocumentService) {
        this.staffService = staffService;
        this.staffPhotoService = staffPhotoService;
        this.staffDocumentService = staffDocumentService;
    }

    // The tenant app's staff roster — ORG_ADMIN-only, same
    // /api/v1/admin/** matcher as creation. Not open to any authenticated
    // staff member the way GET /api/v1/facilities or /api/v1/organization
    // are: a full roster (contact details, roles, last login) is admin
    // territory, not something every staff member needs to see about their
    // colleagues.
    @GetMapping("/api/v1/admin/staff")
    public ResponseEntity<Map<String, Object>> list() {
        List<StaffRosterEntry> items = staffService.listStaff().stream().map(StaffRosterEntry::from).toList();
        return ResponseEntity.ok(Map.of("items", items));
    }

    // Covered by SecurityConfig's existing /api/v1/admin/** -> ORG_ADMIN
    // matcher — no security config change needed for this.
    @PostMapping("/api/v1/admin/staff")
    public ResponseEntity<StaffSummary> create(@Valid @RequestBody CreateStaffRequest request,
                                                @AuthenticationPrincipal AuthenticatedPrincipal admin) {
        // additionalFacilityIds is optional in the request body — a caller
        // that omits it entirely gets treated the same as one that sends [].
        List<UUID> additionalFacilityIds =
                request.additionalFacilityIds() == null ? List.of() : request.additionalFacilityIds();
        var command = new StaffService.CreateStaffCommand(
                request.firstName(), request.lastName(), request.employeeNumber(), request.idNumber(),
                request.email(), request.contactNumber(), request.gender(), request.dateOfBirth(),
                request.employmentStartDate(), request.employmentType(), request.managerId(), request.facilityId(),
                additionalFacilityIds, request.department(), request.designation(), request.roleId(),
                request.sancNumber(), request.sancExpiryDate(), request.hpcsaNumber(), request.hpcsaExpiryDate(),
                request.sapcNumber(), request.sapcExpiryDate(),
                request.emergencyContactName(), request.emergencyContactRelationship(),
                request.emergencyContactPhone(), request.temporaryPassword());
        User created = staffService.createStaff(command, admin.userId());
        List<String> additionalGeozoneCodes = request.additionalGeozoneCodes() == null
                ? List.of() : request.additionalGeozoneCodes();
        if (!additionalGeozoneCodes.isEmpty()) {
            List<UUID> allFacilityIds = new java.util.ArrayList<>();
            allFacilityIds.add(request.facilityId());
            allFacilityIds.addAll(additionalFacilityIds);
            staffService.updateFacilityAssignments(created.getId(), allFacilityIds,
                    additionalGeozoneCodes, admin.userId());
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(StaffSummary.from(created));
    }

    // Same /api/v1/admin/** -> ORG_ADMIN matcher as create() above — any
    // org admin can reset any staff member's password, including another
    // admin's (the actual fix for "an admin is locked out and there's no
    // other way back in" at the tenant level, same problem
    // PlatformController's platform-side admin-reset endpoint solves for
    // when there's nobody left inside the org at all).
    @PostMapping("/api/v1/admin/staff/{id}/reset-password")
    public ResponseEntity<ResetPasswordResponse> resetPassword(@PathVariable UUID id,
                                                                 @AuthenticationPrincipal AuthenticatedPrincipal admin) {
        String temporaryPassword = staffService.resetPassword(id, admin.userId());
        return ResponseEntity.ok(new ResetPasswordResponse(temporaryPassword));
    }

    @PostMapping("/api/v1/admin/staff/{id}/enable")
    public ResponseEntity<Void> enable(@PathVariable UUID id, @AuthenticationPrincipal AuthenticatedPrincipal admin) {
        staffService.setEnabled(id, true, admin.userId());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/api/v1/admin/staff/{id}/disable")
    public ResponseEntity<Void> disable(@PathVariable UUID id, @AuthenticationPrincipal AuthenticatedPrincipal admin) {
        staffService.setEnabled(id, false, admin.userId());
        return ResponseEntity.noContent().build();
    }

    // temporaryPassword returned exactly once — same discipline as
    // StaffSummary's own creation-time counterpart never re-exposing it.
    public record ResetPasswordResponse(String temporaryPassword) {
    }

    // A staff member leaving is its own operation, not an update to the
    // creation form — see the comment on StaffService.offboardStaff() for
    // why employmentEndDate isn't part of CreateStaffRequest.
    @PostMapping("/api/v1/admin/staff/{id}/offboard")
    public ResponseEntity<Void> offboard(@PathVariable UUID id, @Valid @RequestBody OffboardStaffRequest request,
                                          @AuthenticationPrincipal AuthenticatedPrincipal admin) {
        staffService.offboardStaff(id, request.employmentEndDate(), admin.userId());
        return ResponseEntity.noContent().build();
    }

    // The reverse of offboard() above — StaffService.reboardStaff()'s own
    // why-note on why this is its own lever rather than reusing enable().
    @PostMapping("/api/v1/admin/staff/{id}/reboard")
    public ResponseEntity<Void> reboard(@PathVariable UUID id, @AuthenticationPrincipal AuthenticatedPrincipal admin) {
        staffService.reboardStaff(id, admin.userId());
        return ResponseEntity.noContent().build();
    }

    // The other half of "change employment status," alongside offboard()
    // above — that one means "this person left"; this means "their contract
    // type changed while they're still here" (a secondment ending, contract
    // converting to permanent, etc.). Never touches status/employmentEndDate.
    @PostMapping("/api/v1/admin/staff/{id}/employment-type")
    public ResponseEntity<Void> updateEmploymentType(@PathVariable UUID id,
                                                       @Valid @RequestBody UpdateEmploymentTypeRequest request,
                                                       @AuthenticationPrincipal AuthenticatedPrincipal admin) {
        staffService.updateEmploymentType(id, request.employmentType(), admin.userId());
        return ResponseEntity.noContent().build();
    }

    // The read half — GET .../staff feeds the roster table, this feeds the
    // edit-details form, which needs fields the roster summary never
    // carries (StaffService.get()'s own why-note).
    @GetMapping("/api/v1/admin/staff/{id}")
    public ResponseEntity<StaffDetailResponse> get(@PathVariable UUID id) {
        return ResponseEntity.ok(StaffDetailResponse.from(staffService.get(id)));
    }

    @GetMapping("/api/v1/admin/staff/{id}/facilities")
    public StaffService.FacilityAssignments facilities(@PathVariable UUID id) {
        return staffService.facilityAssignments(id);
    }

    @PutMapping("/api/v1/admin/staff/{id}/facilities")
    public StaffService.FacilityAssignments updateFacilities(@PathVariable UUID id,
            @Valid @RequestBody UpdateStaffFacilitiesRequest request,
            @AuthenticationPrincipal AuthenticatedPrincipal admin) {
        return staffService.updateFacilityAssignments(id, request.facilityIds(), request.geozoneCodes(), admin.userId());
    }

    public record UpdateStaffFacilitiesRequest(@NotNull List<@NotNull UUID> facilityIds,
                                               List<@NotBlank @Size(max = 60) String> geozoneCodes) { }

    // The general "edit this person's own details" endpoint — StaffService.
    // updateDetails()'s own why-note on exactly what this does and
    // deliberately doesn't cover. POST, not PATCH, matching every other
    // mutation in this controller (StaffController has no PATCH endpoints
    // to be consistent with instead).
    @PostMapping("/api/v1/admin/staff/{id}/details")
    public ResponseEntity<StaffSummary> updateDetails(@PathVariable UUID id,
                                                        @Valid @RequestBody UpdateStaffDetailsRequest request,
                                                        @AuthenticationPrincipal AuthenticatedPrincipal admin) {
        var command = new StaffService.UpdateStaffDetailsCommand(
                request.firstName(), request.lastName(), request.contactNumber(), request.idNumber(),
                request.department(), request.designation(), request.managerId(), request.dateOfBirth(),
                request.sancNumber(), request.sancExpiryDate(), request.hpcsaNumber(), request.hpcsaExpiryDate(),
                request.sapcNumber(), request.sapcExpiryDate(), request.emergencyContactName(),
                request.emergencyContactRelationship(), request.emergencyContactPhone());
        User updated = staffService.updateDetails(id, command, admin.userId());
        return ResponseEntity.ok(StaffSummary.from(updated));
    }

    // Separate from staff creation on purpose — race/disability/background-
    // check/health-clearance data arrives later and is more sensitive than
    // the rest of the profile. Callable repeatedly as new information comes
    // in; StaffService.recordComplianceDetails() upserts rather than
    // erroring on a second call.
    @PostMapping("/api/v1/admin/staff/{id}/compliance")
    public ResponseEntity<Void> recordCompliance(@PathVariable UUID id,
                                                   @Valid @RequestBody RecordComplianceRequest request,
                                                   @AuthenticationPrincipal AuthenticatedPrincipal admin) {
        var command = new StaffService.RecordComplianceCommand(request.race(), request.disabilityStatus(),
                request.backgroundCheckDate(), request.backgroundCheckStatus(),
                request.occupationalHealthClearanceDate());
        staffService.recordComplianceDetails(id, command, admin.userId());
        return ResponseEntity.noContent().build();
    }

    // Multipart, not JSON — deliberately no @Valid/@RequestBody. File-type
    // validation happens inside StaffPhotoService rather than Bean
    // Validation annotations, which have nothing to attach to on a
    // MultipartFile parameter. Callable any time after creation, not just
    // once — a second upload replaces the first (see StaffPhotoService's
    // why-note on the deterministic S3 key).
    @PostMapping(value = "/api/v1/admin/staff/{id}/photo", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<PhotoUploadResponse> uploadPhoto(@PathVariable UUID id,
                                                            @RequestParam("file") MultipartFile file) {
        String url = staffPhotoService.uploadPhoto(id, file);
        return ResponseEntity.ok(new PhotoUploadResponse(url));
    }

    // Qualification certificates, professional registration proof, ID
    // copies, contracts and other HR paperwork — PatientController's own
    // upload/list/download-url trio (StaffDocumentService's why-note),
    // just against a staff member instead of a patient. Multipart, not
    // JSON, same reasoning as uploadPhoto() above. Repeatable, not
    // one-shot — a renewed certificate or an updated CV is a new row, never
    // a replacement (V36's own why-note).
    @PostMapping(value = "/api/v1/admin/staff/{id}/documents", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<StaffDocumentSummary> uploadDocument(@PathVariable UUID id,
                                                                 @RequestParam("file") MultipartFile file,
                                                                 @RequestParam StaffDocumentType documentType,
                                                                 @AuthenticationPrincipal AuthenticatedPrincipal admin) {
        StaffDocument document = staffDocumentService.upload(id, documentType, file, admin.userId());
        return ResponseEntity.status(HttpStatus.CREATED).body(StaffDocumentSummary.from(document));
    }

    @GetMapping("/api/v1/admin/staff/{id}/documents")
    public ResponseEntity<Map<String, Object>> listDocuments(@PathVariable UUID id) {
        List<StaffDocumentSummary> items =
                staffDocumentService.list(id).stream().map(StaffDocumentSummary::from).toList();
        return ResponseEntity.ok(Map.of("items", items));
    }

    // A fresh presigned URL per call, never the stored s3Key or a permanent
    // link — StaffDocumentService.getDownloadUrl()'s own why-note. The
    // frontend fetches this, then navigates the browser straight to the
    // returned URL; the file bytes themselves never round-trip through this
    // API the way an upload does.
    @GetMapping("/api/v1/admin/staff/{id}/documents/{documentId}/download-url")
    public ResponseEntity<Map<String, String>> getDocumentDownloadUrl(@PathVariable UUID id,
                                                                        @PathVariable UUID documentId) {
        String url = staffDocumentService.getDownloadUrl(id, documentId);
        return ResponseEntity.ok(Map.of("url", url));
    }

    // Unlike patient documents (no delete path exists — PREG-US-017's
    // "impossible to delete" reasoning), a staff HR attachment carries no
    // audit requirement to keep a mistaken upload around forever
    // (StaffDocumentService.delete()'s own why-note): the actual
    // qualification data of record lives on User's own sancNumber/
    // hpcsaNumber/sapcNumber fields, never derived from a scanned file.
    @DeleteMapping("/api/v1/admin/staff/{id}/documents/{documentId}")
    public ResponseEntity<Void> deleteDocument(@PathVariable UUID id, @PathVariable UUID documentId) {
        staffDocumentService.delete(id, documentId);
        return ResponseEntity.noContent().build();
    }

    public record CreateStaffRequest(
            @NotBlank String firstName, @NotBlank String lastName,
            @NotBlank @Size(max = 30) String employeeNumber,
            @Pattern(regexp = "^[0-9]{13}$") String idNumber,
            @NotBlank @Email String email,
            @NotBlank @Pattern(regexp = "^\\+?[0-9]{9,15}$") String contactNumber,
            @NotNull Gender gender, LocalDate dateOfBirth, LocalDate employmentStartDate,
            EmploymentType employmentType, UUID managerId,
            @NotNull UUID facilityId, List<UUID> additionalFacilityIds,
            List<@NotBlank @Size(max = 60) String> additionalGeozoneCodes,
            String department, String designation, @NotNull UUID roleId,
            String sancNumber, LocalDate sancExpiryDate, String hpcsaNumber, LocalDate hpcsaExpiryDate,
            String sapcNumber, LocalDate sapcExpiryDate,
            String emergencyContactName, String emergencyContactRelationship,
            @Pattern(regexp = "^\\+?[0-9]{9,15}$") String emergencyContactPhone,
            @NotBlank @Size(min = 8) String temporaryPassword) {
    }

    public record OffboardStaffRequest(@NotNull LocalDate employmentEndDate) {
    }

    public record UpdateEmploymentTypeRequest(@NotNull EmploymentType employmentType) {
    }

    public record UpdateStaffDetailsRequest(
            @NotBlank String firstName, @NotBlank String lastName,
            @NotBlank @Pattern(regexp = "^\\+?[0-9]{9,15}$") String contactNumber,
            @Pattern(regexp = "^[0-9]{13}$") String idNumber, String department, String designation,
            UUID managerId, LocalDate dateOfBirth, String sancNumber, LocalDate sancExpiryDate, String hpcsaNumber,
            LocalDate hpcsaExpiryDate, String sapcNumber, LocalDate sapcExpiryDate, String emergencyContactName,
            String emergencyContactRelationship,
            @Pattern(regexp = "^\\+?[0-9]{9,15}$") String emergencyContactPhone) {
    }

    // race/disabilityStatus deliberately not @NotBlank — declining to
    // answer has to be representable, not just "not asked yet."
    public record RecordComplianceRequest(
            @Pattern(regexp = "^(AFRICAN|COLOURED|INDIAN|WHITE|OTHER|PREFER_NOT_TO_SAY)$") String race,
            @Pattern(regexp = "^(NONE|DISABLED|PREFER_NOT_TO_SAY)$") String disabilityStatus,
            LocalDate backgroundCheckDate, BackgroundCheckStatus backgroundCheckStatus,
            LocalDate occupationalHealthClearanceDate) {
    }

    public record PhotoUploadResponse(String profilePhotoUrl) {
    }

    // s3Key deliberately excluded — StaffDocumentService.getDownloadUrl()
    // is the only sanctioned way to actually fetch the file (PatientDocumentSummary's
    // own precedent for the same exclusion).
    public record StaffDocumentSummary(UUID id, StaffDocumentType documentType, String originalFilename,
                                        String contentType, long fileSize, Instant uploadedAt) {
        static StaffDocumentSummary from(StaffDocument d) {
            return new StaffDocumentSummary(d.getId(), d.getDocumentType(), d.getOriginalFilename(),
                    d.getContentType(), d.getFileSize(), d.getUploadedAt());
        }
    }

    // The edit-details form's own read/write shape — everything
    // UpdateStaffDetailsRequest can change, plus enough read-only context
    // (employeeNumber, email, status) for the form to display without a
    // second call. Never the User entity itself — same passwordHash-leak
    // reasoning as StaffSummary above.
    public record StaffDetailResponse(
            UUID id, String employeeNumber, String email, String firstName, String lastName, String contactNumber,
            String idNumber, String department, String designation, UUID managerId, LocalDate dateOfBirth,
            String sancNumber, LocalDate sancExpiryDate, String hpcsaNumber, LocalDate hpcsaExpiryDate,
            String sapcNumber, LocalDate sapcExpiryDate, String emergencyContactName,
            String emergencyContactRelationship, String emergencyContactPhone, UUID facilityId, String status,
            String profilePhotoUrl) {
        static StaffDetailResponse from(User u) {
            return new StaffDetailResponse(u.getId(), u.getEmployeeNumber(), u.getEmail(), u.getFirstName(),
                    u.getLastName(), u.getContactNumber(), u.getIdNumber(), u.getDepartment(), u.getDesignation(),
                    u.getManagerId(), u.getDateOfBirth(), u.getSancNumber(), u.getSancExpiryDate(),
                    u.getHpcsaNumber(), u.getHpcsaExpiryDate(), u.getSapcNumber(), u.getSapcExpiryDate(),
                    u.getEmergencyContactName(), u.getEmergencyContactRelationship(), u.getEmergencyContactPhone(),
                    u.getFacilityId(), u.getStatus().name(), u.getProfilePhotoUrl());
        }
    }

    // Never return the User entity itself — it carries passwordHash, and
    // Jackson serializes every field it can see. Mapping to a DTO here
    // isn't optional polish; it's the only thing standing between this
    // endpoint and a leaked hash in a JSON response.
    public record StaffSummary(UUID id, String employeeNumber, String email, String firstName, String lastName,
                                UUID facilityId, boolean mustChangePassword) {
        static StaffSummary from(User u) {
            return new StaffSummary(u.getId(), u.getEmployeeNumber(), u.getEmail(), u.getFirstName(),
                    u.getLastName(), u.getFacilityId(), u.isMustChangePassword());
        }
    }

    // The roster's own row shape — roles is a list because user_roles has
    // no cardinality constraint (StaffService.StaffRosterEntry's own
    // why-note), even though a typical staff member holds exactly one today.
    public record StaffRosterEntry(UUID id, String employeeNumber, String firstName, String lastName, String email,
                                    String contactNumber, List<String> roles, UUID facilityId, String status,
                                    Instant lastLoginAt, EmploymentType employmentType, LocalDate employmentEndDate) {
        static StaffRosterEntry from(StaffService.StaffRosterEntry entry) {
            return new StaffRosterEntry(entry.id(), entry.employeeNumber(), entry.firstName(), entry.lastName(),
                    entry.email(), entry.contactNumber(), entry.roles(), entry.facilityId(),
                    entry.status().name(), entry.lastLoginAt(), entry.employmentType(), entry.employmentEndDate());
        }
    }
}
