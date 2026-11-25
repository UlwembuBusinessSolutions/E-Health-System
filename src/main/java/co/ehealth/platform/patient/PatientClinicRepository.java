package co.ehealth.platform.patient;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PatientClinicRepository extends JpaRepository<PatientClinic, UUID> {

    List<PatientClinic> findByPatientIdOrderByJoinedAtAsc(UUID patientId);

    List<PatientClinic> findByPatientIdIn(Collection<UUID> patientIds);

    Optional<PatientClinic> findByPatientIdAndFacilityId(UUID patientId, UUID facilityId);

    // File numbers are stored upper-cased (uq_patient_clinics_file_number).
    Optional<PatientClinic> findByFacilityIdAndFileNumber(UUID facilityId, String fileNumber);

    List<PatientClinic> findByFileNumber(String fileNumber);

    // Adds the clinic unless the patient already attends it. ON CONFLICT
    // rather than check-then-insert, so two visits opened at once can never
    // fail on the unique constraint (and take the visit down with them).
    // Returns 1 when the clinic was added.
    @Modifying
    @Query(value = "INSERT INTO patient_clinics (id, patient_id, facility_id, how_joined, joined_at, joined_by_user_id) "
            + "VALUES (gen_random_uuid(), :patientId, :facilityId, :howJoined, :joinedAt, :userId) "
            + "ON CONFLICT (patient_id, facility_id) DO NOTHING", nativeQuery = true)
    int addIfAbsent(@Param("patientId") UUID patientId, @Param("facilityId") UUID facilityId,
                    @Param("howJoined") String howJoined, @Param("joinedAt") Instant joinedAt,
                    @Param("userId") UUID userId);
}
