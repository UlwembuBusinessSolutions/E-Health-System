package co.ehealth.platform.facility;

import co.ehealth.platform.core.security.AuthenticatedPrincipal;
import co.ehealth.platform.identity.User;
import co.ehealth.platform.identity.UserRepository;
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
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;

// GET only exists to feed the admin staff-creation form's clinic dropdown.
// POST is the minimum write this slice can't skip — see FacilityService's
// why-note. Full Facility CRUD is Backend 1's territory, out of scope here;
// SecurityConfig gates POST to ORG_ADMIN specifically, since GET already
// needs to stay open to any authenticated staff member.
@RestController
public class FacilityController {

    private final FacilityRepository facilityRepository;
    private final FacilityService facilityService;
    private final UserRepository userRepository;
    private final FacilityAccess facilityAccess;

    public FacilityController(FacilityRepository facilityRepository, FacilityService facilityService,
            UserRepository userRepository, FacilityAccess facilityAccess) {
        this.facilityRepository = facilityRepository;
        this.facilityService = facilityService;
        this.userRepository = userRepository;
        this.facilityAccess = facilityAccess;
    }

    // "home" marks the caller's own facility, so clinic pickers open on the
    // clinic the person works at instead of the first one alphabetically.
    @GetMapping("/api/v1/facilities")
    public Map<String, Object> list(@AuthenticationPrincipal AuthenticatedPrincipal principal) {
        UUID home = principal == null ? null
                : userRepository.findById(principal.userId()).map(User::getFacilityId).orElse(null);
        var accessibleFacilities = principal == null ? facilityRepository.findByActiveTrueOrderByNameAsc()
                : facilityRepository.findAllById(facilityAccess.facilityIds(principal.userId())).stream()
                        .filter(f -> f.isActive()).sorted(java.util.Comparator.comparing(Facility::getName,
                                String.CASE_INSENSITIVE_ORDER)).toList();
        return Map.of("items", accessibleFacilities.stream()
                .map(f -> new FacilityChoice(f.getId(), f.getName(), f.getType(), f.getId().equals(home),
                        f.getGeozoneCode()))
                .toList());
    }

    public record FacilityChoice(UUID id, String name, FacilityType type, boolean home, String geozoneCode) { }

    @PostMapping("/api/v1/facilities")
    public ResponseEntity<FacilitySummary> create(@Valid @RequestBody CreateFacilityRequest request) {
        Facility facility = facilityService.create(request.name(), request.code(), request.type(),
                request.address(), request.phone(), request.operatingHours(), null,
                request.geofenceLatitude(), request.geofenceLongitude(), request.geofenceRadiusMeters(),
                request.geozoneCode());
        return ResponseEntity.status(HttpStatus.CREATED).body(FacilitySummary.from(facility));
    }

    public record CreateFacilityRequest(
            @NotBlank String name, @NotBlank @Size(max = 20) String code,
            @NotNull FacilityType type, String address, String phone, String operatingHours,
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

    public record FacilitySummary(UUID id, String name, String code, FacilityType type) {
        static FacilitySummary from(Facility f) {
            return new FacilitySummary(f.getId(), f.getName(), f.getCode(), f.getType());
        }
    }
}
