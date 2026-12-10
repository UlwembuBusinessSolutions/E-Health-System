package co.ehealth.platform.pharmacy.stock;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PharmacyStockTransferRepository extends JpaRepository<PharmacyStockTransfer, UUID> {

    List<PharmacyStockTransfer> findBySourceFacilityIdOrDestinationFacilityIdOrderByInitiatedAtDesc(
            UUID sourceFacilityId, UUID destinationFacilityId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM PharmacyStockTransfer t WHERE t.id = :id")
    Optional<PharmacyStockTransfer> lockById(@Param("id") UUID id);
}
