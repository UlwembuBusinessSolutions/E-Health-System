package co.ehealth.platform.biometrics;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface FingerAnnotationRepository extends JpaRepository<FingerAnnotation, UUID> {

    List<FingerAnnotation> findBySessionIdIn(Collection<UUID> sessionIds);
}
