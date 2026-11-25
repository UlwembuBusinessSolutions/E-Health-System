package co.ehealth.platform.pharmacy.catalogue;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface CatalogueLookupRepository extends JpaRepository<CatalogueLookup, UUID> {

    // Labels are unique per list whatever their case (the table's own index).
    @Query("SELECT l FROM CatalogueLookup l WHERE l.list = :list AND LOWER(l.label) = LOWER(:label)")
    Optional<CatalogueLookup> findByListAndLabel(@Param("list") CatalogueList list, @Param("label") String label);
}
