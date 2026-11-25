package co.ehealth.platform.patient;

import co.ehealth.platform.core.security.AuthenticatedPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

// A patient's dependants (V65). Same gating as PatientProfileController: any
// signed-in staff member, with PREG:VIEW / PREG:MANAGE checked in the service.
@RestController
public class PatientDependantController {

    private final PatientDependantService dependantService;

    public PatientDependantController(PatientDependantService dependantService) {
        this.dependantService = dependantService;
    }

    @GetMapping("/api/v1/patients/{id}/dependants")
    public ResponseEntity<Map<String, Object>> list(@PathVariable UUID id) {
        LocalDate today = dependantService.today();
        return ResponseEntity.ok(Map.of("items",
                dependantService.list(id).stream().map(d -> DependantResponse.from(d, today)).toList()));
    }

    @PostMapping("/api/v1/patients/{id}/dependants")
    public ResponseEntity<DependantResponse> add(@PathVariable UUID id, @Valid @RequestBody DependantRequest request,
                                                 @AuthenticationPrincipal AuthenticatedPrincipal staff) {
        return ResponseEntity.status(HttpStatus.CREATED).body(DependantResponse.from(
                dependantService.add(id, request.toInput(), staff.userId()), dependantService.today()));
    }

    @DeleteMapping("/api/v1/patients/{id}/dependants/{dependantId}")
    public ResponseEntity<Void> remove(@PathVariable UUID id, @PathVariable UUID dependantId,
                                       @AuthenticationPrincipal AuthenticatedPrincipal staff) {
        dependantService.remove(id, dependantId, staff.userId());
        return ResponseEntity.noContent().build();
    }

    // idNumber, or else dateOfBirth, or else ageYears gives the date of birth.
    public record DependantRequest(@NotBlank @Size(max = 100) String firstName,
                                   @NotBlank @Size(max = 100) String lastName,
                                   @Size(max = 13) String idNumber, LocalDate dateOfBirth, Integer ageYears,
                                   @NotNull DependantRelationship relationship,
                                   @Size(max = 60) String relationshipOther, @Size(max = 3) String dependantCode) {
        PatientDependantService.DependantInput toInput() {
            return new PatientDependantService.DependantInput(firstName, lastName, idNumber, dateOfBirth, ageYears,
                    relationship, relationshipOther, dependantCode);
        }
    }

    // ageYears is today's age; dateOfBirthEstimated when it came from an age
    // given at the desk rather than an ID number or a birth date.
    public record DependantResponse(UUID id, String firstName, String lastName, String idNumber,
                                    LocalDate dateOfBirth, boolean dateOfBirthEstimated, Integer ageYears,
                                    DependantRelationship relationship, String relationshipOther,
                                    String dependantCode, Instant createdAt) {
        static DependantResponse from(PatientDependant d, LocalDate today) {
            return new DependantResponse(d.getId(), d.getFirstName(), d.getLastName(), d.getIdNumber(),
                    d.getDateOfBirth(), d.isDateOfBirthEstimated(), d.ageOn(today), d.getRelationship(),
                    d.getRelationshipOther(), d.getDependantCode(), d.getCreatedAt());
        }
    }
}
