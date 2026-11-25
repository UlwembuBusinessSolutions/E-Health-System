package co.ehealth.platform.patient;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface PatientNextOfKinRepository extends JpaRepository<PatientNextOfKin, UUID> {

    List<PatientNextOfKin> findByPatientIdOrderByCreatedAtAsc(UUID patientId);

    long countByPatientId(UUID patientId);
}
