package co.ehealth.platform.pharmacy.catalogue;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface FacilityStockProfileRepository extends JpaRepository<FacilityStockProfile, UUID> {

    Optional<FacilityStockProfile> findByProductIdAndFacilityId(UUID productId, UUID facilityId);
}
