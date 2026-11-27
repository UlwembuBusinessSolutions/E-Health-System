package co.ehealth.platform.visit;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public interface VisitRepository extends JpaRepository<Visit, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select v from Visit v where v.id = :id")
    java.util.Optional<Visit> findForSms(@Param("id") UUID id);

    // TriageService.getPatientVitalsHistory() — every visit this patient has
    // ever had, across every facility, so that method can pull the vitals
    // captured against each one. Order doesn't matter here; only the ids
    // are used, and the assessments themselves get their own ordering.
    List<Visit> findByPatientId(UUID patientId);

    // VisitService.getPatientVisitHistory() — the patient record's own
    // Visits tab, newest first (same convention TriageService's patient-wide
    // vitals list already reads most-recent-first).
    List<Visit> findByPatientIdOrderByVisitDateTimeDesc(UUID patientId);

    // A visit by its number (VST261117-03): the visit itself, not a transfer leg.
    java.util.Optional<Visit> findFirstByVisitNumberIgnoreCaseAndTransferredFromVisitIdIsNull(String visitNumber);

    // Visit numbers (V71): the organisation's next sequence for a day. The
    // upsert locks the day's counter row until the transaction ends, so two
    // visits opened at once never get the same number.
    @Modifying
    @Query(value = "INSERT INTO visit_number_counters (day, last_number) VALUES (:day, 1) "
            + "ON CONFLICT (day) DO UPDATE SET last_number = visit_number_counters.last_number + 1",
            nativeQuery = true)
    void bumpVisitSequence(@Param("day") LocalDate day);

    @Query(value = "SELECT last_number FROM visit_number_counters WHERE day = :day", nativeQuery = true)
    int currentVisitSequence(@Param("day") LocalDate day);

    default int nextVisitSequence(LocalDate day) {
        bumpVisitSequence(day);
        return currentVisitSequence(day);
    }
}
