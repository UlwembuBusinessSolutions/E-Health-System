package co.ehealth.platform.visit;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ConsultationRoomRepository extends JpaRepository<ConsultationRoom, UUID> {

    List<ConsultationRoom> findByFacilityIdOrderBySortOrderAscNameAsc(UUID facilityId);

    List<ConsultationRoom> findAllByOrderBySortOrderAscNameAsc();

    Optional<ConsultationRoom> findByFacilityIdAndNameIgnoreCase(UUID facilityId, String name);
}
