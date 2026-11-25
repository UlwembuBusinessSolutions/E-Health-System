package co.ehealth.platform.pharmacy.requisition;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RequisitionIssueRepository extends JpaRepository<RequisitionIssue, UUID> {

    List<RequisitionIssue> findByRequisitionIdOrderByIssuedAtAsc(UUID requisitionId);

    Optional<RequisitionIssue> findByIdempotencyKey(String idempotencyKey);
}
