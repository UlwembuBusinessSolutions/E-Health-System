package co.ehealth.platform.facility;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Map;
import java.util.UUID;

// TenantContext selects the organization's schema. SecurityConfig restricts /admin/** to ORG_ADMIN.
@RestController
@RequestMapping("/api/v1/admin/facilities")
public class FacilityAdminController {
    private final FacilityService service;

    public FacilityAdminController(FacilityService service) { this.service = service; }

    @GetMapping
    public Map<String, List<FacilityDetails>> list() {
        return Map.of("items", service.list().stream().map(FacilityDetails::from).toList());
    }

    @PostMapping
    public ResponseEntity<FacilityDetails> create(@Valid @RequestBody FacilityRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(FacilityDetails.from(service.create(
                request.name().trim(), request.code().trim(), request.type(),
                request.address(), request.phone(), request.operatingHours(), request.dispensingFacilityId(),
                request.geofenceLatitude(), request.geofenceLongitude(), request.geofenceRadiusMeters(),
                request.geozoneCode())));
    }

    @PatchMapping("/{id}")
    public FacilityDetails update(@PathVariable UUID id, @Valid @RequestBody FacilityRequest request) {
        return FacilityDetails.from(service.update(id, request.name().trim(), request.code().trim(), request.type(),
                request.address(), request.phone(), request.operatingHours(), request.dispensingFacilityId(),
                request.geofenceLatitude(), request.geofenceLongitude(), request.geofenceRadiusMeters(),
                request.geozoneCode()));
    }

    @PatchMapping("/{id}/status")
    public FacilityDetails updateStatus(@PathVariable UUID id, @Valid @RequestBody FacilityStatusRequest request) {
        return FacilityDetails.from(service.setActive(id, request.active()));
    }

    public record FacilityStatusRequest(@NotNull Boolean active) {}

    public record FacilityRequest(@NotBlank @Size(max = 200) String name,
            @NotBlank @Size(max = 20) String code, @NotNull FacilityType type,
            @Size(max = 300) String address, @Size(max = 20) String phone,
            @Size(max = 200) String operatingHours, UUID dispensingFacilityId,
            @DecimalMin("-90.0") @DecimalMax("90.0") Double geofenceLatitude,
            @DecimalMin("-180.0") @DecimalMax("180.0") Double geofenceLongitude,
            @Min(50) @Max(50000) Integer geofenceRadiusMeters, @Size(max = 60) String geozoneCode) {
        @AssertTrue(message = "Set latitude, longitude, and radius together, or leave all three blank.")
        public boolean isGeozoneComplete() {
            int provided = (geofenceLatitude == null ? 0 : 1) + (geofenceLongitude == null ? 0 : 1)
                    + (geofenceRadiusMeters == null ? 0 : 1);
            return provided == 0 || provided == 3;
        }
    }

    public record FacilityDetails(UUID id, String name, String code, FacilityType type, String address,
                                  String phone, String operatingHours, boolean active, UUID dispensingFacilityId,
                                  Double geofenceLatitude, Double geofenceLongitude, Integer geofenceRadiusMeters,
                                  String geozoneCode) {
        static FacilityDetails from(Facility facility) {
            return new FacilityDetails(facility.getId(), facility.getName(), facility.getCode(), facility.getType(),
                    facility.getAddress(), facility.getPhone(), facility.getOperatingHours(), facility.isActive(),
                    facility.getDispensingFacilityId(), facility.getGeofenceLatitude(),
                    facility.getGeofenceLongitude(), facility.getGeofenceRadiusMeters(), facility.getGeozoneCode());
        }
    }
}
