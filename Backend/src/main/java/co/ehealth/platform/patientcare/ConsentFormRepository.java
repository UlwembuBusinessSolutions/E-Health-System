package co.ehealth.platform.patientcare;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface ConsentFormRepository extends JpaRepository<ConsentForm, UUID> {

    // Every form the patient has signed, on any visit, newest first.
    List<ConsentForm> findByPatientIdOrderBySignedAtDesc(UUID patientId);
}
