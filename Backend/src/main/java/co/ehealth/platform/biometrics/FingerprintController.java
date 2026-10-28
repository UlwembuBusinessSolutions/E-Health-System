package co.ehealth.platform.biometrics;

import co.ehealth.platform.biometrics.FingerprintService.CaptureCommand;
import co.ehealth.platform.biometrics.FingerprintService.CurrentFinger;
import co.ehealth.platform.biometrics.FingerprintService.CurrentFingerprints;
import co.ehealth.platform.core.security.AuthenticatedPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

// Fingerprints for patients (under /api/v1/patients, PREG-permissioned in
// FingerprintService) and for staff (under /api/v1/admin/staff, so ORG_ADMIN
// only, same as the rest of staff management). JSON rather than multipart: the
// scanner agent already hands the web app base64 PNGs, and one sitting is a
// single request of up to ten of them.
@RestController
public class FingerprintController {

    private final FingerprintService fingerprintService;

    public FingerprintController(FingerprintService fingerprintService) {
        this.fingerprintService = fingerprintService;
    }

    @PostMapping("/api/v1/patients/{id}/fingerprints")
    public ResponseEntity<FingerprintsResponse> captureForPatient(@PathVariable UUID id,
                                                                  @Valid @RequestBody CaptureRequest request,
                                                                  @AuthenticationPrincipal AuthenticatedPrincipal staff) {
        CurrentFingerprints saved = fingerprintService.captureForPatient(id, request.toCommand(), staff.userId());
        return ResponseEntity.status(HttpStatus.CREATED).body(FingerprintsResponse.from(saved));
    }

    @GetMapping("/api/v1/patients/{id}/fingerprints")
    public ResponseEntity<FingerprintsResponse> patientFingerprints(@PathVariable UUID id) {
        return ResponseEntity.ok(FingerprintsResponse.from(fingerprintService.patientFingerprints(id)));
    }

    @GetMapping("/api/v1/patients/{id}/fingerprints/images/{imageId}")
    public ResponseEntity<byte[]> patientImage(@PathVariable UUID id, @PathVariable UUID imageId) {
        return png(fingerprintService.patientImage(id, imageId));
    }

    @PostMapping("/api/v1/admin/staff/{id}/fingerprints")
    public ResponseEntity<FingerprintsResponse> captureForStaff(@PathVariable UUID id,
                                                                @Valid @RequestBody CaptureRequest request,
                                                                @AuthenticationPrincipal AuthenticatedPrincipal admin) {
        CurrentFingerprints saved = fingerprintService.captureForStaff(id, request.toCommand(), admin.userId());
        return ResponseEntity.status(HttpStatus.CREATED).body(FingerprintsResponse.from(saved));
    }

    @GetMapping("/api/v1/admin/staff/{id}/fingerprints")
    public ResponseEntity<FingerprintsResponse> staffFingerprints(@PathVariable UUID id) {
        return ResponseEntity.ok(FingerprintsResponse.from(fingerprintService.staffFingerprints(id)));
    }

    @GetMapping("/api/v1/admin/staff/{id}/fingerprints/images/{imageId}")
    public ResponseEntity<byte[]> staffImage(@PathVariable UUID id, @PathVariable UUID imageId) {
        return png(fingerprintService.staffImage(id, imageId));
    }

    // Decrypted on the way out, so never cached anywhere: the browser shows it
    // from memory and drops it when the page closes.
    private static ResponseEntity<byte[]> png(byte[] bytes) {
        return ResponseEntity.ok()
                .contentType(MediaType.IMAGE_PNG)
                .cacheControl(CacheControl.noStore())
                .body(bytes);
    }

    // ---- Request ---------------------------------------------------------------

    public record CaptureRequest(
            @NotNull ConsentGivenBy consentGivenBy,
            @Size(max = 100) String stationId,
            @Size(max = 200) String deviceModel,
            @Size(max = 10) List<@NotNull @Valid CapturedFingerRequest> fingers,
            @Size(max = 10) List<@NotNull @Valid MissingFingerRequest> missing) {

        CaptureCommand toCommand() {
            return new CaptureCommand(consentGivenBy, stationId, deviceModel,
                    fingers == null ? List.of() : fingers.stream().map(CapturedFingerRequest::toInput).toList(),
                    missing == null ? List.of() : missing.stream().map(MissingFingerRequest::toInput).toList());
        }
    }

    public record CapturedFingerRequest(
            @NotNull FingerPosition position,
            @NotNull CaptureMode captureMode,
            @NotBlank String image,
            @NotNull @Min(0) @Max(100) Integer nfiq2,
            @NotNull Liveness liveness,
            @NotNull Integer dpi,
            @Size(max = 300) String lowQualityReason) {

        FingerprintService.CapturedFinger toInput() {
            return new FingerprintService.CapturedFinger(position, captureMode, image, nfiq2, liveness, dpi,
                    lowQualityReason);
        }
    }

    public record MissingFingerRequest(
            @NotNull FingerPosition position,
            @NotNull FingerAnnotationType type,
            @Size(max = 300) String note) {

        FingerprintService.MissingFinger toInput() {
            return new FingerprintService.MissingFinger(position, type, note);
        }
    }

    // ---- Response --------------------------------------------------------------

    public enum FingerStatus {
        CAPTURED,
        MISSING,
        NOT_CAPTURED
    }

    // Never carries the S3 key or the image bytes; imageId is fetched
    // separately through the image endpoint above.
    public record FingerSummary(FingerPosition position, FingerStatus status, UUID imageId, Integer nfiq2,
                                CaptureMode captureMode, Liveness liveness, String lowQualityReason,
                                FingerAnnotationType missingType, String note, Instant capturedAt,
                                String capturedByName, String stationId) {

        static FingerSummary from(CurrentFinger finger) {
            if (finger.image() != null) {
                FingerprintImage image = finger.image();
                return new FingerSummary(finger.position(), FingerStatus.CAPTURED, image.getId(),
                        image.getNfiq2Score(), image.getCaptureMode(), image.getLiveness(),
                        finger.lowQuality() != null ? finger.lowQuality().getNote() : null, null, null,
                        finger.session().getCapturedAt(), finger.capturedByName(), finger.session().getStationId());
            }
            if (finger.missing() != null) {
                return new FingerSummary(finger.position(), FingerStatus.MISSING, null, null, null, null, null,
                        finger.missing().getAnnotationType(), finger.missing().getNote(),
                        finger.session().getCapturedAt(), finger.capturedByName(), finger.session().getStationId());
            }
            return new FingerSummary(finger.position(), FingerStatus.NOT_CAPTURED, null, null, null, null, null,
                    null, null, null, null, null);
        }
    }

    public record FingerprintsResponse(List<FingerSummary> fingers, int sessionCount, Instant lastCapturedAt) {

        static FingerprintsResponse from(CurrentFingerprints current) {
            Instant last = current.fingers().stream()
                    .map(CurrentFinger::session).filter(Objects::nonNull)
                    .map(FingerprintCaptureSession::getCapturedAt)
                    .max(Instant::compareTo).orElse(null);
            return new FingerprintsResponse(current.fingers().stream().map(FingerSummary::from).toList(),
                    current.sessionCount(), last);
        }
    }
}
