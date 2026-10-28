package co.ehealth.platform.biometrics;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface FingerprintImageRepository extends JpaRepository<FingerprintImage, UUID> {

    List<FingerprintImage> findBySessionIdIn(Collection<UUID> sessionIds);
}
