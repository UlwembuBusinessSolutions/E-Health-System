package co.ehealth.platform.pharmacy.requisition;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface RequisitionEventRepository extends JpaRepository<RequisitionEvent, UUID> {

    List<RequisitionEvent> findByRequisitionIdOrderByOccurredAtAsc(UUID requisitionId);
}
