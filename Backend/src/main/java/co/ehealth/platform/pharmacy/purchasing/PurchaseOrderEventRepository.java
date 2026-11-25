package co.ehealth.platform.pharmacy.purchasing;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface PurchaseOrderEventRepository extends JpaRepository<PurchaseOrderEvent, UUID> {

    List<PurchaseOrderEvent> findByPurchaseOrderIdOrderByOccurredAtAsc(UUID purchaseOrderId);
}
