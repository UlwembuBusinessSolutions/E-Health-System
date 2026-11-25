package co.ehealth.platform.pharmacy.supplier;

import co.ehealth.platform.core.audit.AuditDetails;
import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.pharmacy.stock.PharmacyValidationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.UUID;

// Each clinic's default supplier (Tshwane's "Set Default"). A clinic has at
// most one; replacing another needs the caller to confirm (force).
@Service
public class DefaultSupplierService {

    private final SupplierService supplierService;
    private final DefaultSupplierRepository defaultRepository;
    private final AuditLogService auditLogService;
    private final Clock clock;

    public DefaultSupplierService(SupplierService supplierService, DefaultSupplierRepository defaultRepository,
                                  AuditLogService auditLogService, Clock clock) {
        this.supplierService = supplierService;
        this.defaultRepository = defaultRepository;
        this.auditLogService = auditLogService;
        this.clock = clock;
    }

    // facilityId defaults to the supplier's own clinic.
    @Transactional
    public void makeDefault(UUID supplierId, UUID facilityId, boolean force, UUID actorUserId) {
        PharmacySupplier supplier = supplierService.get(supplierId);
        UUID clinicId = facilityId != null ? facilityId : supplier.getFacilityId();
        if (clinicId == null) {
            throw new PharmacyValidationException("Choose the clinic to make " + supplier.getName()
                    + " the default supplier for.");
        }
        if (!supplier.isActive()) {
            throw new InvalidSupplierStateException("\"" + supplier.getName()
                    + "\" is inactive. Make it active before making it a default supplier.");
        }
        String clinic = supplierService.clinicName(clinicId);
        if (clinic == null) {
            throw new PharmacyValidationException("That clinic no longer exists.");
        }
        DefaultSupplier current = defaultRepository.findById(clinicId).orElse(null);
        if (current != null && current.getSupplierId().equals(supplierId)) {
            return;
        }
        String previous = current == null ? null : supplierService.get(current.getSupplierId()).getName();
        if (current != null && !force) {
            throw new DefaultSupplierConflictException(previous + " is the default supplier for " + clinic
                    + ". Make " + supplier.getName() + " the default instead?");
        }
        if (current == null) {
            defaultRepository.save(new DefaultSupplier(clinicId, supplierId, actorUserId, clock.instant()));
        } else {
            current.replace(supplierId, actorUserId, clock.instant());
            defaultRepository.save(current);
        }
        auditLogService.append(actorUserId, clinicId, "SUPPLIER_DEFAULT_SET", "PharmacySupplier",
                supplierId.toString(), previous == null ? null : AuditDetails.of("clinic", clinic, "defaultSupplier", previous),
                AuditDetails.of("clinic", clinic, "defaultSupplier", supplier.getName()));
    }
}
