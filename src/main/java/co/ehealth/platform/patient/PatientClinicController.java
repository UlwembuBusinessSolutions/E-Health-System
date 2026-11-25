package co.ehealth.platform.patient;

import co.ehealth.platform.core.security.AuthenticatedPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

// The clinics a patient attends (V67) and Add New Patient's "Is the patient
// from another clinic?" lookup. Same gating as PatientProfileController: any
// signed-in staff member, with PREG:VIEW / PREG:MANAGE checked in the service.
@RestController
public class PatientClinicController {

    private final PatientClinicService clinicService;

    public PatientClinicController(PatientClinicService clinicService) {
        this.clinicService = clinicService;
    }

    // Exact lookup by SA ID, MPI, file number (any clinic) or passport /
    // asylum permit number: the patient, where they registered and their clinics.
    @GetMapping("/api/v1/patients/lookup")
    public ResponseEntity<Map<String, Object>> lookup(@RequestParam PatientClinicService.LookupBy by,
                                                      @RequestParam String value) {
        return ResponseEntity.ok(Map.of("items", clinicService.lookup(by, value).stream()
                .map(PatientProfileController.SearchHitResponse::from).toList()));
    }

    @GetMapping("/api/v1/patients/{id}/clinics")
    public ResponseEntity<Map<String, Object>> list(@PathVariable UUID id) {
        List<PatientClinicService.ClinicView> clinics = clinicService.list(id);
        PatientClinicService.ClinicView registeredAt = PatientClinicService.registeredAt(clinics);
        // Map.of refuses nulls: registeredAt is absent for a patient registered without a clinic.
        return ResponseEntity.ok(registeredAt == null
                ? Map.of("items", clinics.stream().map(ClinicResponse::from).toList())
                : Map.of("registeredAt", ClinicResponse.from(registeredAt),
                        "items", clinics.stream().map(ClinicResponse::from).toList()));
    }

    // "Add to this clinic" for a patient from another clinic (optionally with
    // the file number it opens for them), or a file number for a clinic they
    // already attend without one.
    @PostMapping("/api/v1/patients/{id}/clinics")
    public ResponseEntity<ClinicResponse> join(@PathVariable UUID id, @Valid @RequestBody JoinClinicRequest request,
                                               @AuthenticationPrincipal AuthenticatedPrincipal staff) {
        return ResponseEntity.ok(ClinicResponse.from(
                clinicService.join(id, request.facilityId(), request.fileNumber(), staff.userId())));
    }

    public record JoinClinicRequest(@NotNull UUID facilityId, @Size(max = 20) String fileNumber) {
    }

    public record ClinicResponse(UUID id, UUID facilityId, String facilityName, String fileNumber,
                                 ClinicJoinedHow howJoined, Instant joinedAt) {
        static ClinicResponse from(PatientClinicService.ClinicView c) {
            return new ClinicResponse(c.id(), c.facilityId(), c.facilityName(), c.fileNumber(), c.howJoined(),
                    c.joinedAt());
        }
    }
}
