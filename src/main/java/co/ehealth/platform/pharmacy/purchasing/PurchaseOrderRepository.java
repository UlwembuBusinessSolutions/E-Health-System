package co.ehealth.platform.pharmacy.purchasing;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PurchaseOrderRepository extends JpaRepository<PurchaseOrder, UUID> {

    @Query(value = "SELECT nextval('pharmacy_purchase_order_number_seq')", nativeQuery = true)
    long nextOrderNumberValue();

    Optional<PurchaseOrder> findByRequestId(UUID requestId);

    // Decisions and posting take the row lock, so two people acting on one
    // order at once are handled one after the other.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM PurchaseOrder o WHERE o.id = :id")
    Optional<PurchaseOrder> findByIdForUpdate(@Param("id") UUID id);

    // Same scope as the unique index: a cancelled order frees its voucher.
    @Query("SELECT COUNT(o) > 0 FROM PurchaseOrder o WHERE LOWER(o.voucherNumber) = LOWER(:voucher)"
            + " AND o.status <> co.ehealth.platform.pharmacy.purchasing.PurchaseOrderStatus.CANCELLED"
            + " AND (:excludeId IS NULL OR o.id <> :excludeId)")
    boolean voucherTaken(@Param("voucher") String voucher, @Param("excludeId") UUID excludeId);

    // The latest order per supplier in one grouped query, for the supplier
    // list. Cancelled and declined orders were never sent, so they don't count.
    @Query("SELECT new co.ehealth.platform.pharmacy.purchasing.SupplierLastOrdered(o.supplierId, MAX(o.createdAt)) "
            + "FROM PurchaseOrder o WHERE o.facilityId = :facilityId AND o.supplierId IN :supplierIds "
            + "AND o.status NOT IN (co.ehealth.platform.pharmacy.purchasing.PurchaseOrderStatus.CANCELLED,"
            + " co.ehealth.platform.pharmacy.purchasing.PurchaseOrderStatus.DECLINED) "
            + "GROUP BY o.supplierId")
    List<SupplierLastOrdered> latestOrderBySupplier(@Param("facilityId") UUID facilityId,
                                                    @Param("supplierIds") Collection<UUID> supplierIds);

    // Used when two suppliers are merged: the orders follow the survivor.
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE PurchaseOrder o SET o.supplierId = :targetId WHERE o.supplierId = :sourceId")
    void repointSupplier(@Param("sourceId") UUID sourceId, @Param("targetId") UUID targetId);
}
