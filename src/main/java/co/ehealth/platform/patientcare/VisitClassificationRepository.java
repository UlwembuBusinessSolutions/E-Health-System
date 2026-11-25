package co.ehealth.platform.patientcare;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface VisitClassificationRepository extends JpaRepository<VisitClassification, UUID> {

    List<VisitClassification> findByVisitIdOrderByAddedAtAscIdAsc(UUID visitId);
}
