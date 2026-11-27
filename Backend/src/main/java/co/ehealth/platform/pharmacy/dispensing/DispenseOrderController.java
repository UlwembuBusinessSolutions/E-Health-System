package co.ehealth.platform.pharmacy.dispensing;

import co.ehealth.platform.core.security.AuthenticatedPrincipal;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

// Pharmacy → Dispensing: the list (Tshwane Dispensing) and the order page
// (Tshwane Dispensing/order/{id}).
@RestController
public class DispenseOrderController {

    private final DispenseOrderService service;

    public DispenseOrderController(DispenseOrderService service) {
        this.service = service;
    }

    @GetMapping("/api/v1/pharmacy/dispensing")
    public List<DispenseOrderService.ListRow> list(@RequestParam UUID facilityId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) String state, @RequestParam(required = false) UUID clinicId,
            @RequestParam(required = false) String q) {
        return service.list(facilityId, from, to, state, clinicId, q);
    }

    @GetMapping("/api/v1/prescriptions/{id}/dispense-order")
    public DispenseOrderService.OrderHeader header(@PathVariable UUID id,
            @AuthenticationPrincipal AuthenticatedPrincipal actor) {
        return service.header(id, actor.userId());
    }

    @PostMapping("/api/v1/prescriptions/{id}/dispense-order")
    public DispenseOrderService.OrderOutcome dispense(@PathVariable UUID id,
            @RequestBody DispenseOrderService.OrderInput input, @AuthenticationPrincipal AuthenticatedPrincipal actor) {
        return service.dispense(id, input, actor.userId());
    }

    public record ReturnRequest(String note) {
    }

    @PostMapping("/api/v1/prescriptions/{id}/return-to-clinic")
    public DispenseOrderService.ReturnOutcome returnToClinic(@PathVariable UUID id, @RequestBody ReturnRequest request,
            @AuthenticationPrincipal AuthenticatedPrincipal actor) {
        return service.returnToClinic(id, request == null ? null : request.note(), actor.userId());
    }

    @PostMapping("/api/v1/prescriptions/{id}/call")
    public DispenseOrderService.Called call(@PathVariable UUID id, @AuthenticationPrincipal AuthenticatedPrincipal actor) {
        return service.call(id, actor.userId());
    }
}
