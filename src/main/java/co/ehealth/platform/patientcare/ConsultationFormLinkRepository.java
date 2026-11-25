package co.ehealth.platform.patientcare;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface ConsultationFormLinkRepository extends JpaRepository<ConsultationFormLink, UUID> {

    List<ConsultationFormLink> findByStreamCodeInOrderBySortOrderAsc(List<String> streamCodes);

    List<ConsultationFormLink> findAllByOrderByStreamCodeAscSortOrderAsc();
}
