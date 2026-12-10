package co.ehealth.platform.visit;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface QueueCounterRepository extends JpaRepository<QueueCounter, UUID> {
    List<QueueCounter> findByFacilityIdAndActiveTrueOrderByNameAsc(UUID facilityId);
    Optional<QueueCounter> findByIdAndFacilityIdAndActiveTrue(UUID id, UUID facilityId);
    boolean existsByFacilityIdAndNameIgnoreCase(UUID facilityId, String name);
}
