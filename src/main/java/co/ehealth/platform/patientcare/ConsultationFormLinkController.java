package co.ehealth.platform.patientcare;

import co.ehealth.platform.core.security.AuthenticatedPrincipal;
import co.ehealth.platform.patientcare.ConsultationFormLinkService.Link;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

// Settings -> Streams: the consultation forms each reason opens. Under
// /api/v1/admin/** (organisation admins only).
@RestController
public class ConsultationFormLinkController {

    private final ConsultationFormLinkService service;

    public ConsultationFormLinkController(ConsultationFormLinkService service) {
        this.service = service;
    }

    @GetMapping("/api/v1/admin/consultation-forms")
    public Map<String, Object> catalogue() {
        return Map.of("forms", service.catalogue(), "links", service.links());
    }

    public record LinkRequest(String streamCode, UUID subStreamId, List<String> formCodes) {
    }

    @PutMapping("/api/v1/admin/consultation-forms/links")
    public Link set(@RequestBody LinkRequest request, @AuthenticationPrincipal AuthenticatedPrincipal staff) {
        return service.set(request.streamCode(), request.subStreamId(), request.formCodes(), staff.userId());
    }
}
