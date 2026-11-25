package co.ehealth.platform.pharmacy.catalogue;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface ProductCatalogueRepository extends JpaRepository<ProductCatalogueEntry, UUID> {
}
