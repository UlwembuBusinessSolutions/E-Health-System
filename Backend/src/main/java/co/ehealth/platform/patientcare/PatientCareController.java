package co.ehealth.platform.patientcare;

import co.ehealth.platform.core.security.AuthenticatedPrincipal;
import co.ehealth.platform.patientcare.ClinicalFormService.EntryView;
import co.ehealth.platform.patientcare.ConsentForm.Acknowledgement;
import co.ehealth.platform.patientcare.ConsentForm.Decision;
import co.ehealth.platform.patientcare.ConsentForm.Signer;
import co.ehealth.platform.patientcare.ConsentService.ConsentView;
import co.ehealth.platform.patientcare.ConsentSignatureStorage.Party;
import co.ehealth.platform.patientcare.PatientCareService.CareView;
import co.ehealth.platform.patientcare.PatientCareService.ClassificationInput;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

// Clinical Services -> Patient Care.
@RestController
public class PatientCareController {

    private final PatientCareService careService;
    private final ConsentService consentService;
    private final ClinicalFormService formService;

    public PatientCareController(PatientCareService careService, ConsentService consentService,
                                 ClinicalFormService formService) {
        this.careService = careService;
        this.consentService = consentService;
        this.formService = formService;
    }

    // ---- The visit: clinician and classifications ----------------------------

    @GetMapping("/api/v1/visits/{visitId}/care")
    public CareView care(@PathVariable UUID visitId) {
        return careService.get(visitId);
    }

    @GetMapping("/api/v1/facilities/{facilityId}/clinicians")
    public Map<String, Object> clinicians(@PathVariable UUID facilityId) {
        return Map.of("items", careService.clinicians(facilityId));
    }

    public record ClinicianRequest(UUID clinicianUserId) {
    }

    @PutMapping("/api/v1/visits/{visitId}/care/clinician")
    public CareView assignClinician(@PathVariable UUID visitId, @RequestBody ClinicianRequest request,
                                    @AuthenticationPrincipal AuthenticatedPrincipal staff) {
        return careService.assignClinician(visitId, request.clinicianUserId(), staff.userId());
    }

    public record ClassificationsRequest(List<ClassificationInput> items) {
    }

    @PutMapping("/api/v1/visits/{visitId}/care/classifications")
    public CareView setClassifications(@PathVariable UUID visitId, @RequestBody ClassificationsRequest request,
                                       @AuthenticationPrincipal AuthenticatedPrincipal staff) {
        return careService.setClassifications(visitId, request.items(), staff.userId());
    }

    // ---- Consent forms ------------------------------------------------------------

    public record ConsentResponse(UUID id, UUID visitId, String visitNumber, Decision decision, String procedure,
                                  Signer signedBy, String guardianName, List<Acknowledgement> acknowledgements,
                                  String statement, String healthWorkerName, Instant signedAt) {
        static ConsentResponse from(ConsentView v) {
            ConsentForm f = v.form();
            return new ConsentResponse(f.getId(), f.getVisitId(), v.visitNumber(), f.getDecision(),
                    f.getProcedureDescription(), f.getSignedBy(), f.getGuardianName(), f.getAcknowledgements(),
                    f.getStatement(), v.healthWorkerName(), f.getSignedAt());
        }
    }

    @GetMapping("/api/v1/patients/{patientId}/consent-forms")
    public Map<String, Object> consentForms(@PathVariable UUID patientId) {
        return Map.of("items", consentService.listForPatient(patientId).stream().map(ConsentResponse::from).toList());
    }

    // Multipart: the answers as fields, the two signatures as PNG files.
    @PostMapping(value = "/api/v1/visits/{visitId}/consent-forms", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ConsentResponse> signConsent(
            @PathVariable UUID visitId, @RequestParam Decision decision, @RequestParam String procedure,
            @RequestParam Signer signedBy, @RequestParam(required = false) String guardianName,
            @RequestParam(required = false) List<Acknowledgement> acknowledgements,
            @RequestParam(required = false) MultipartFile clientSignature,
            @RequestParam(required = false) MultipartFile healthWorkerSignature,
            @AuthenticationPrincipal AuthenticatedPrincipal staff) {
        ConsentView signed = consentService.sign(new ConsentService.SignCommand(visitId, decision, procedure, signedBy,
                guardianName, acknowledgements, bytes(clientSignature), bytes(healthWorkerSignature)), staff.userId());
        return ResponseEntity.status(HttpStatus.CREATED).body(ConsentResponse.from(signed));
    }

    // A signature is part of the clinical record: sent to the signed-in user, never cached.
    @GetMapping("/api/v1/consent-forms/{id}/signatures/{party}")
    public ResponseEntity<byte[]> signature(@PathVariable UUID id, @PathVariable Party party) {
        return ResponseEntity.ok().contentType(MediaType.IMAGE_PNG).cacheControl(CacheControl.noStore())
                .body(consentService.signature(id, party));
    }

    private static byte[] bytes(MultipartFile file) {
        if (file == null || file.isEmpty() || file.getSize() > ConsentSignatureStorage.MAX_BYTES) {
            return null;
        }
        try {
            return file.getBytes();
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to read the signature", e);
        }
    }

    // ---- Clinical forms -----------------------------------------------------------

    public record FormEntryResponse(UUID id, String formCode, Map<String, Object> answers, UUID visitId,
                                    String visitNumber, String recordedByName, Instant recordedAt) {
        static FormEntryResponse from(EntryView v) {
            ClinicalFormEntry e = v.entry();
            return new FormEntryResponse(e.getId(), e.getFormCode(), e.getAnswers(), e.getVisitId(), v.visitNumber(),
                    v.recordedByName(), e.getRecordedAt());
        }
    }

    // The group's forms as this patient gets them, with their current answers.
    @GetMapping("/api/v1/patients/{patientId}/clinical-forms")
    public Map<String, Object> clinicalForms(@PathVariable UUID patientId, @RequestParam String group) {
        ClinicalFormService.PatientForms forms = formService.forPatient(patientId, group);
        return Map.of("forms", forms.forms(),
                "entries", forms.entries().stream().map(FormEntryResponse::from).toList());
    }

    public record SaveFormRequest(Map<String, Object> answers) {
    }

    // Saved during a visit (Patient Care -> First Visit).
    @PostMapping("/api/v1/visits/{visitId}/clinical-forms/{formCode}")
    public ResponseEntity<FormEntryResponse> saveForm(@PathVariable UUID visitId, @PathVariable String formCode,
                                                      @RequestBody SaveFormRequest request,
                                                      @AuthenticationPrincipal AuthenticatedPrincipal staff) {
        return ResponseEntity.status(HttpStatus.CREATED).body(FormEntryResponse.from(
                formService.saveOnVisit(visitId, formCode, request.answers(), staff.userId())));
    }

    // Updated from the patient record (First visit tab), outside a visit.
    @PostMapping("/api/v1/patients/{patientId}/clinical-forms/{formCode}")
    public ResponseEntity<FormEntryResponse> saveFormOnRecord(@PathVariable UUID patientId,
                                                              @PathVariable String formCode,
                                                              @RequestBody SaveFormRequest request,
                                                              @AuthenticationPrincipal AuthenticatedPrincipal staff) {
        return ResponseEntity.status(HttpStatus.CREATED).body(FormEntryResponse.from(
                formService.saveOnRecord(patientId, formCode, request.answers(), staff.userId())));
    }

    // Every saved version of one form, newest first.
    @GetMapping("/api/v1/patients/{patientId}/clinical-forms/{formCode}/history")
    public Map<String, Object> formHistory(@PathVariable UUID patientId, @PathVariable String formCode) {
        return Map.of("items", formService.history(patientId, formCode).stream().map(FormEntryResponse::from).toList());
    }
}
