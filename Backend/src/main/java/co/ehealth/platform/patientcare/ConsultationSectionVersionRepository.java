package co.ehealth.platform.patientcare;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface ConsultationSectionVersionRepository extends JpaRepository<ConsultationSectionVersion, UUID> {

    List<ConsultationSectionVersion> findByRecordIdOrderByVersionDesc(UUID recordId);
}
