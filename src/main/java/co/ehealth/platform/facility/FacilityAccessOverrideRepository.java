package co.ehealth.platform.facility;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FacilityAccessOverrideRepository extends JpaRepository<FacilityAccessOverride, UUID> {
    boolean existsByUserIdAndFacilityIdAndRevokedAtIsNullAndExpiresAtAfter(
            UUID userId, UUID facilityId, Instant now);

    List<FacilityAccessOverride> findByUserIdAndRevokedAtIsNullAndExpiresAtAfterOrderByExpiresAtAsc(
            UUID userId, Instant now);

    Optional<FacilityAccessOverride> findByIdAndUserIdAndRevokedAtIsNull(UUID id, UUID userId);
}
