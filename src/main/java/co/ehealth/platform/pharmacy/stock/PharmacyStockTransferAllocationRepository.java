package co.ehealth.platform.pharmacy.stock;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface PharmacyStockTransferAllocationRepository
        extends JpaRepository<PharmacyStockTransferAllocation, UUID> {
    List<PharmacyStockTransferAllocation> findByTransferLineIdInOrderByTransferLineIdAsc(Collection<UUID> lineIds);
}
