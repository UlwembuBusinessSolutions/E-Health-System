package com.company.fingerprint.web;

import com.company.fingerprint.domain.FingerprintRecord;
import com.company.fingerprint.service.FingerprintException;
import com.company.fingerprint.service.FingerprintService;
import com.company.fingerprint.web.ApiDtos.EnrollRequest;
import com.company.fingerprint.web.ApiDtos.EnrollResponse;
import com.company.fingerprint.web.ApiDtos.FingerprintSummary;
import com.company.fingerprint.web.ApiDtos.IdentifyRequest;
import com.company.fingerprint.web.ApiDtos.IdentifyResponse;
import com.company.fingerprint.web.ApiDtos.VerifyRequest;
import com.company.fingerprint.web.ApiDtos.VerifyResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.util.Base64;
import java.util.List;

/**
 * REST API used by React (plain HTTPS requests; the WebSocket is only between React and the agent).
 *
 * AUTHENTICATION: protect these endpoints with your existing login (e.g. Spring Security + JWT)
 * so only logged-in receptionists can call them. "Principal" is then the receptionist,
 * which is recorded in the audit trail.
 */
@RestController
@RequestMapping("/api/v1")
public class FingerprintController {

    private final FingerprintService service;

    public FingerprintController(FingerprintService service) {
        this.service = service;
    }

    @PostMapping("/fingerprints/enroll")
    @ResponseStatus(HttpStatus.CREATED)
    public EnrollResponse enroll(@Valid @RequestBody EnrollRequest req, Principal principal) {
        var r = service.enroll(req.userId(), req.finger(), decode(req.image()), req.dpi(), req.quality(),
                req.stationId(), operator(principal));
        return new EnrollResponse(r.fingerprintId(), r.userId(), r.finger());
    }

    @PostMapping("/fingerprints/verify")
    public VerifyResponse verify(@Valid @RequestBody VerifyRequest req, Principal principal) {
        var r = service.verify(req.userId(), decode(req.image()), req.dpi(), req.stationId(), operator(principal));
        return new VerifyResponse(r.match(), r.score(), r.matchedFinger());
    }

    @PostMapping("/fingerprints/identify")
    public IdentifyResponse identify(@Valid @RequestBody IdentifyRequest req, Principal principal) {
        var r = service.identify(decode(req.image()), req.dpi(), req.stationId(), operator(principal));
        return new IdentifyResponse(r.match(), r.userId(), r.finger(), r.score());
    }

    @GetMapping("/users/{userId}/fingerprints")
    public List<FingerprintSummary> list(@PathVariable String userId) {
        return service.list(userId).stream().map(FingerprintController::summary).toList();
    }

    @DeleteMapping("/fingerprints/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable long id, Principal principal) {
        service.delete(id, operator(principal));
    }

    private static FingerprintSummary summary(FingerprintRecord r) {
        return new FingerprintSummary(r.getId(), r.getFinger(), r.getQuality(), r.getStationId(),
                r.getEnrolledBy(), r.getCreatedAt());
    }

    private static byte[] decode(String base64) {
        try {
            return Base64.getDecoder().decode(base64);
        } catch (IllegalArgumentException e) {
            throw new FingerprintException(HttpStatus.BAD_REQUEST, "INVALID_IMAGE", "Image is not valid base64");
        }
    }

    private static String operator(Principal principal) {
        return principal != null ? principal.getName() : "unauthenticated";
    }
}
