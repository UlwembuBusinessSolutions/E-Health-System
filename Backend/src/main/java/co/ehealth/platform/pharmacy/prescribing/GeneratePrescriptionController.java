package co.ehealth.platform.pharmacy.prescribing;

import co.ehealth.platform.core.security.AuthenticatedPrincipal;
import co.ehealth.platform.pharmacy.prescribing.GeneratePrescriptionService.Context;
import co.ehealth.platform.pharmacy.prescribing.GeneratePrescriptionService.Details;
import co.ehealth.platform.pharmacy.prescribing.GeneratePrescriptionService.GenerateInput;
import co.ehealth.platform.pharmacy.prescribing.GeneratePrescriptionService.Generated;
import co.ehealth.platform.pharmacy.prescribing.GeneratePrescriptionService.Options;
import co.ehealth.platform.pharmacy.prescribing.PatientAllergyService.AllergyRecord;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

// Generate prescription (Patient Care -> Consultation), the patient's coded
// allergies, and the prescription details the pharmacy and the print use.
@RestController
public class GeneratePrescriptionController {

    private final GeneratePrescriptionService service;
    private final PatientAllergyService allergies;

    public GeneratePrescriptionController(GeneratePrescriptionService service, PatientAllergyService allergies) {
        this.service = service;
        this.allergies = allergies;
    }

    @GetMapping("/api/v1/visits/{visitId}/prescription/context")
    public Context context(@PathVariable UUID visitId, @AuthenticationPrincipal AuthenticatedPrincipal staff) {
        return service.context(visitId, staff.userId());
    }

    public record OptionsRequest(List<UUID> diagnosisIds, List<UUID> productIds) {
    }

    @PostMapping("/api/v1/visits/{visitId}/prescription/options")
    public Options options(@PathVariable UUID visitId, @RequestBody OptionsRequest body) {
        return service.options(visitId, body.diagnosisIds(), body.productIds());
    }

    @PostMapping("/api/v1/visits/{visitId}/prescription")
    public ResponseEntity<Generated> generate(@PathVariable UUID visitId, @RequestBody GenerateInput body,
                                              @AuthenticationPrincipal AuthenticatedPrincipal staff) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.generate(visitId, body, staff.userId()));
    }

    @GetMapping("/api/v1/prescriptions/{id}/details")
    public Details details(@PathVariable UUID id) {
        return service.details(id);
    }

    @GetMapping("/api/v1/patients/{patientId}/prescription-summaries")
    public Map<String, Object> summaries(@PathVariable UUID patientId) {
        return Map.of("items", service.forPatient(patientId));
    }

    // ---- The patient's allergies ----------------------------------------------

    @GetMapping("/api/v1/patients/{patientId}/allergies")
    public AllergyRecord patientAllergies(@PathVariable UUID patientId) {
        return allergies.view(patientId);
    }

    public record AddAllergyRequest(UUID allergyId, String reaction) {
    }

    @PostMapping("/api/v1/patients/{patientId}/allergies")
    public AllergyRecord addAllergy(@PathVariable UUID patientId, @RequestBody AddAllergyRequest body,
                                    @AuthenticationPrincipal AuthenticatedPrincipal staff) {
        return allergies.add(patientId, body.allergyId(), body.reaction(), staff.userId());
    }

    public record RemoveAllergyRequest(String reason) {
    }

    @PostMapping("/api/v1/patients/{patientId}/allergies/{patientAllergyId}/remove")
    public AllergyRecord removeAllergy(@PathVariable UUID patientId, @PathVariable UUID patientAllergyId,
                                       @RequestBody RemoveAllergyRequest body,
                                       @AuthenticationPrincipal AuthenticatedPrincipal staff) {
        return allergies.remove(patientId, patientAllergyId, body.reason(), staff.userId());
    }

    @PostMapping("/api/v1/patients/{patientId}/allergies/none-known")
    public AllergyRecord noneKnown(@PathVariable UUID patientId, @AuthenticationPrincipal AuthenticatedPrincipal staff) {
        return allergies.confirmNoneKnown(patientId, staff.userId());
    }
}
