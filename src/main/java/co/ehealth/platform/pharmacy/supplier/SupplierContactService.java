package co.ehealth.platform.pharmacy.supplier;

import co.ehealth.platform.core.audit.AuditDetails;
import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.pharmacy.stock.ChangedFields;
import co.ehealth.platform.pharmacy.stock.PharmacyValidationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

// A supplier's contact persons: add, change, remove. Each change is audited
// against the supplier.
@Service
public class SupplierContactService {

    private final SupplierService supplierService;
    private final SupplierContactRepository contactRepository;
    private final AuditLogService auditLogService;
    private final Clock clock;

    public SupplierContactService(SupplierService supplierService, SupplierContactRepository contactRepository,
                                  AuditLogService auditLogService, Clock clock) {
        this.supplierService = supplierService;
        this.contactRepository = contactRepository;
        this.auditLogService = auditLogService;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<SupplierContact> list(UUID supplierId) {
        supplierService.get(supplierId);
        return contactRepository.findBySupplierIdOrderByFirstNameAscLastNameAsc(supplierId);
    }

    @Transactional
    public SupplierContact add(UUID supplierId, SupplierContactDetails details, UUID actorUserId) {
        PharmacySupplier supplier = supplierService.get(supplierId);
        SupplierContactDetails clean = SupplierRules.clean(details);
        SupplierContact contact = contactRepository.save(new SupplierContact(supplierId, clean, clock.instant()));
        auditLogService.append(actorUserId, supplier.getFacilityId(), "SUPPLIER_CONTACT_ADDED", "PharmacySupplier",
                supplierId.toString(), null, AuditDetails.of(snapshot(supplier, clean)));
        return contact;
    }

    @Transactional
    public SupplierContact update(UUID supplierId, UUID contactId, SupplierContactDetails details, UUID actorUserId) {
        PharmacySupplier supplier = supplierService.get(supplierId);
        SupplierContact contact = find(supplierId, contactId);
        SupplierContactDetails clean = SupplierRules.clean(details);
        Object[] before = snapshot(supplier, contact.details());
        Object[] after = snapshot(supplier, clean);
        if (!Arrays.equals(before, after)) {
            contact.apply(clean, clock.instant());
            contactRepository.save(contact);
            ChangedFields changes = ChangedFields.between(before, after, "supplier", "contact");
            auditLogService.append(actorUserId, supplier.getFacilityId(), "SUPPLIER_CONTACT_UPDATED",
                    "PharmacySupplier", supplierId.toString(), changes.before(), changes.after());
        }
        return contact;
    }

    @Transactional
    public void remove(UUID supplierId, UUID contactId, UUID actorUserId) {
        PharmacySupplier supplier = supplierService.get(supplierId);
        SupplierContact contact = find(supplierId, contactId);
        contactRepository.delete(contact);
        auditLogService.append(actorUserId, supplier.getFacilityId(), "SUPPLIER_CONTACT_REMOVED", "PharmacySupplier",
                supplierId.toString(), AuditDetails.of(snapshot(supplier, contact.details())), null);
    }

    private SupplierContact find(UUID supplierId, UUID contactId) {
        return contactRepository.findById(contactId)
                .filter(contact -> contact.getSupplierId().equals(supplierId))
                .orElseThrow(() -> new PharmacyValidationException("That contact person no longer exists."));
    }

    private static Object[] snapshot(PharmacySupplier supplier, SupplierContactDetails c) {
        return new Object[] {"supplier", supplier.getName(), "contact", c.firstName() + " " + c.lastName(),
                "initials", c.initials(), "position", c.position(), "cellPhone", c.cellPhone(),
                "email", c.email(), "phone", c.phone(), "fax", c.fax()};
    }
}
