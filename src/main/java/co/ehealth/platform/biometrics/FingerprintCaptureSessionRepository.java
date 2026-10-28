package co.ehealth.platform.biometrics;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface FingerprintCaptureSessionRepository extends JpaRepository<FingerprintCaptureSession, UUID> {

    List<FingerprintCaptureSession> findBySubjectTypeAndSubjectIdOrderByCapturedAtDesc(
            FingerprintSubjectType subjectType, UUID subjectId);
}
