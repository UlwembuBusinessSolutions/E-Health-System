package co.ehealth.platform.pharmacy.demander;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface CostCentreRepository extends JpaRepository<CostCentre, UUID> {

    List<CostCentre> findByFacilityIdOrderByAccountNumberAsc(UUID facilityId);

    List<CostCentre> findByFacilityIdAndAccountNumberIgnoreCase(UUID facilityId, String accountNumber);
}
