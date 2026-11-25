package co.ehealth.platform.pharmacy.requisition;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface RequisitionRepository extends JpaRepository<Requisition, UUID> {

    @Query(value = "SELECT nextval('pharmacy_requisition_number_seq')", nativeQuery = true)
    long nextNumberValue();

    @Query(value = "SELECT nextval('pharmacy_requisition_issue_number_seq')", nativeQuery = true)
    long nextIssueNumberValue();

    // Issuing and closing take this lock, so two pharmacists pressing Issue at
    // once queue up and the second sees what the first already issued.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM Requisition r WHERE r.id = :id")
    Optional<Requisition> findByIdForUpdate(@Param("id") UUID id);

    // The demander's last requisition sent on its schedule (no off-schedule
    // reason), which fortnightly and monthly schedules count from. A draft
    // being submitted has no submitted_at yet, so it never counts itself.
    @Query("SELECT MAX(r.submittedAt) FROM Requisition r WHERE r.demanderId = :demanderId"
            + " AND r.submittedAt IS NOT NULL AND r.offScheduleReason IS NULL"
            + " AND r.status <> co.ehealth.platform.pharmacy.requisition.RequisitionStatus.CANCELLED")
    Instant lastOnScheduleSubmission(@Param("demanderId") UUID demanderId);
}
