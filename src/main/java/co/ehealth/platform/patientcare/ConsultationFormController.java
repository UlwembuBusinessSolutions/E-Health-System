package co.ehealth.platform.patientcare;

import co.ehealth.platform.core.security.AuthenticatedPrincipal;
import co.ehealth.platform.patientcare.ConsultationFormService.ProgressNotes;
import co.ehealth.platform.patientcare.ConsultationFormService.RecordView;
import co.ehealth.platform.patientcare.ConsultationFormService.SignatureView;
import co.ehealth.platform.patientcare.ConsultationFormService.VisitForms;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;

// Clinical Services -> Patient Care -> Consultation: the visit's consultation
// forms, saving a sub-form, its earlier versions, and the progress notes.
@RestController
public class ConsultationFormController {

    private final ConsultationFormService service;

    public ConsultationFormController(ConsultationFormService service) {
        this.service = service;
    }

    // The forms the visit's classifications open, the sub-forms they use and
    // what is recorded on them so far.
    @GetMapping("/api/v1/visits/{visitId}/consultation-forms")
    public VisitForms forms(@PathVariable UUID visitId, @AuthenticationPrincipal AuthenticatedPrincipal staff) {
        return service.forVisit(visitId, staff.userId());
    }

    // formCode: the form the sub-form was opened from. baseVersion: the
    // version the clinician was looking at (0 for a sub-form not yet recorded).
    // changeReason: required when the sub-form's current version was signed.
    public record SaveSectionRequest(String formCode, Integer baseVersion, Map<String, Object> answers,
                                     String changeReason) {
    }

    @PutMapping("/api/v1/visits/{visitId}/consultation-forms/sections/{sectionCode}")
    public ResponseEntity<RecordView> save(@PathVariable UUID visitId, @PathVariable String sectionCode,
                                           @RequestBody SaveSectionRequest request,
                                           @AuthenticationPrincipal AuthenticatedPrincipal staff) {
        return ResponseEntity.status(HttpStatus.OK).body(service.save(visitId, sectionCode, request.formCode(),
                request.answers(), request.baseVersion(), request.changeReason(), staff.userId()));
    }

    // Every saved version of a sub-form on the visit, newest first.
    @GetMapping("/api/v1/visits/{visitId}/consultation-forms/sections/{sectionCode}/history")
    public Map<String, Object> history(@PathVariable UUID visitId, @PathVariable String sectionCode) {
        return Map.of("items", service.history(visitId, sectionCode));
    }

    // The clinician signs what is recorded on the visit's forms now.
    @PostMapping("/api/v1/visits/{visitId}/consultation-forms/signatures")
    public ResponseEntity<SignatureView> sign(@PathVariable UUID visitId,
                                              @AuthenticationPrincipal AuthenticatedPrincipal staff) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.sign(visitId, staff.userId()));
    }

    @GetMapping("/api/v1/visits/{visitId}/progress-notes")
    public ProgressNotes progressNotes(@PathVariable UUID visitId,
                                       @AuthenticationPrincipal AuthenticatedPrincipal staff) {
        return service.progressNotes(visitId, staff.userId());
    }

    // The patient's visits with consultation forms recorded (patient record).
    @GetMapping("/api/v1/patients/{patientId}/consultation-notes")
    public Map<String, Object> patientNotes(@PathVariable UUID patientId) {
        return Map.of("items", service.forPatient(patientId));
    }
}
