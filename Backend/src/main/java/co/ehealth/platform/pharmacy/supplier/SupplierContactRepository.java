package co.ehealth.platform.pharmacy.supplier;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface SupplierContactRepository extends JpaRepository<SupplierContact, UUID> {

    List<SupplierContact> findBySupplierIdOrderByFirstNameAscLastNameAsc(UUID supplierId);

    @Modifying
    @Query("UPDATE SupplierContact c SET c.supplierId = :target WHERE c.supplierId = :source")
    int repointSupplier(@Param("source") UUID source, @Param("target") UUID target);
}
