package co.ehealth.platform.pharmacy.supplier;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface DefaultSupplierRepository extends JpaRepository<DefaultSupplier, UUID> {

    List<DefaultSupplier> findBySupplierIdIn(Collection<UUID> supplierIds);

    List<DefaultSupplier> findBySupplierId(UUID supplierId);

    @Modifying
    @Query("UPDATE DefaultSupplier d SET d.supplierId = :target WHERE d.supplierId = :source")
    int repointSupplier(@Param("source") UUID source, @Param("target") UUID target);
}
