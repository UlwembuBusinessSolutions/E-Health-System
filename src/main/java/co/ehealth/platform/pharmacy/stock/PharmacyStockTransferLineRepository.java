package co.ehealth.platform.pharmacy.stock;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface PharmacyStockTransferLineRepository extends JpaRepository<PharmacyStockTransferLine, UUID> {
    List<PharmacyStockTransferLine> findByTransferIdOrderByIdAsc(UUID transferId);
}
