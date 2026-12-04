package co.ehealth.platform.facility;

import co.ehealth.platform.core.security.AuthenticatedPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Organization administrators grant auditable, expiring cross-facility cover to a staff member. */
@RestController
@RequestMapping("/api/v1/admin/staff/{staffId}/facility-overrides")
public class StaffFacilityOverrideController {
    private final FacilityAccessOverrideService service;

    public StaffFacilityOverrideController(FacilityAccessOverrideService service) {
        this.service = service;
    }

    @GetMapping
    public Map<String, List<OverrideDetails>> active(@PathVariable UUID staffId) {
        return Map.of("items", service.activeFor(staffId).stream().map(OverrideDetails::from).toList());
    }

    @PostMapping
    public OverrideDetails grant(@PathVariable UUID staffId, @Valid @RequestBody GrantRequest request,
                                 @AuthenticationPrincipal AuthenticatedPrincipal actor) {
        return OverrideDetails.from(service.grant(staffId, request.facilityId(), actor.userId(),
                request.reason(), request.durationMinutes()));
    }

    @DeleteMapping("/{overrideId}")
    public void revoke(@PathVariable UUID staffId, @PathVariable UUID overrideId,
                       @AuthenticationPrincipal AuthenticatedPrincipal actor) {
        service.revoke(staffId, overrideId, actor.userId());
    }

    public record GrantRequest(@NotNull UUID facilityId,
                              @NotBlank @Size(min = 10, max = 500) String reason,
                              @Min(15) @Max(480) int durationMinutes) { }

    public record OverrideDetails(UUID id, UUID staffUserId, UUID facilityId, UUID grantedBy,
                                  String reason, Instant createdAt, Instant expiresAt) {
        static OverrideDetails from(FacilityAccessOverride override) {
            return new OverrideDetails(override.getId(), override.getUserId(), override.getFacilityId(),
                    override.getGrantedBy(), override.getReason(), override.getCreatedAt(), override.getExpiresAt());
        }
    }
}
