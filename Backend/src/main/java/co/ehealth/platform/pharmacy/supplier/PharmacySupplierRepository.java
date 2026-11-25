package co.ehealth.platform.pharmacy.supplier;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface PharmacySupplierRepository extends JpaRepository<PharmacySupplier, UUID> {

    // Same '' sentinel as PharmacyProductRepository.search(): an untyped
    // null inside LOWER(CONCAT(...)) fails PostgreSQL's type inference; for
    // the same reason "any clinic" is a flag beside a placeholder clinic id.
    // Merged-away suppliers are hidden from the default list — their
    // receipts now live under the supplier they were merged into.
    @Query("SELECT s FROM PharmacySupplier s WHERE "
            + "(:search = '' OR LOWER(s.name) LIKE LOWER(CONCAT('%', :search, '%'))"
            + " OR LOWER(COALESCE(s.code, '')) LIKE LOWER(CONCAT('%', :search, '%'))"
            + " OR LOWER(COALESCE(s.shortName, '')) LIKE LOWER(CONCAT('%', :search, '%'))"
            + " OR LOWER(COALESCE(s.contactName, '')) LIKE LOWER(CONCAT('%', :search, '%'))) "
            + "AND (:status IS NULL OR s.status = :status) "
            + "AND (:includeMerged = true OR s.mergedIntoId IS NULL) "
            + "AND (:anyClinic = true OR s.facilityId = :clinicId) "
            + "ORDER BY s.name ASC")
    Page<PharmacySupplier> search(@Param("search") String search, @Param("status") SupplierStatus status,
                                  @Param("includeMerged") boolean includeMerged,
                                  @Param("anyClinic") boolean anyClinic, @Param("clinicId") UUID clinicId,
                                  Pageable pageable);

    List<PharmacySupplier> findByCodeIgnoreCase(String code);

    List<PharmacySupplier> findByEmailIgnoreCase(String email);
}
