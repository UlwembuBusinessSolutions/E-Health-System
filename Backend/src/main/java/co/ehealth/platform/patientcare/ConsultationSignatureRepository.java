package co.ehealth.platform.patientcare;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface ConsultationSignatureRepository extends JpaRepository<ConsultationSignature, UUID> {

    List<ConsultationSignature> findByVisitIdOrderBySignedAtAsc(UUID visitId);
}
