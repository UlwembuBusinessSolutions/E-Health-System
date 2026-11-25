package co.ehealth.platform.pharmacy.demander;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.UUID;

public interface DemanderRepository extends JpaRepository<Demander, UUID> {

    List<Demander> findByFacilityIdAndNameIgnoreCase(UUID facilityId, String name);

    @Query(value = "SELECT nextval('pharmacy_demander_code_seq')", nativeQuery = true)
    long nextCodeNumber();
}
