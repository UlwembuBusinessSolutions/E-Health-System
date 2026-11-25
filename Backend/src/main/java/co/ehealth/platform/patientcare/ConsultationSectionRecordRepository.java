package co.ehealth.platform.patientcare;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ConsultationSectionRecordRepository extends JpaRepository<ConsultationSectionRecord, UUID> {

    List<ConsultationSectionRecord> findByVisitIdOrderByFirstRecordedAtAsc(UUID visitId);

    // Locked: two saves of the same sub-form wait for each other, so the
    // version check can't be passed by both.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from ConsultationSectionRecord r where r.visitId = :visitId and r.sectionCode = :sectionCode")
    Optional<ConsultationSectionRecord> findForUpdate(@Param("visitId") UUID visitId,
                                                      @Param("sectionCode") String sectionCode);

    Optional<ConsultationSectionRecord> findByVisitIdAndSectionCode(UUID visitId, String sectionCode);

    List<ConsultationSectionRecord> findByPatientIdOrderByRecordedAtDesc(UUID patientId);
}
