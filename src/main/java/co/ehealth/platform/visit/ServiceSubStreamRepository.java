package co.ehealth.platform.visit;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ServiceSubStreamRepository extends JpaRepository<ServiceSubStream, UUID> {

    List<ServiceSubStream> findAllByOrderByStreamCodeAscSortOrderAscNameAsc();

    List<ServiceSubStream> findByStreamCodeOrderBySortOrderAscNameAsc(String streamCode);

    Optional<ServiceSubStream> findByStreamCodeAndNameIgnoreCase(String streamCode, String name);

    boolean existsByStreamCodeAndActiveTrue(String streamCode);
}
