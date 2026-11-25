package co.ehealth.platform.pharmacy.demander;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface DemanderProductRepository extends JpaRepository<DemanderProduct, DemanderProduct.Key> {

    List<DemanderProduct> findByDemanderId(UUID demanderId);
}
