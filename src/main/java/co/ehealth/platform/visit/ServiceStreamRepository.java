package co.ehealth.platform.visit;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ServiceStreamRepository extends JpaRepository<ServiceStream, String> {

    List<ServiceStream> findAllByOrderBySortOrderAscNameAsc();

    Optional<ServiceStream> findByNameIgnoreCase(String name);

    Optional<ServiceStream> findFirstByActiveTrueAndTicketLetter(String ticketLetter);
}
