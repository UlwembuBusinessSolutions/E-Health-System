package co.ehealth.platform.pharmacy.supplier;

import co.ehealth.platform.core.audit.AuditDetails;
import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.facility.Facility;
import co.ehealth.platform.facility.FacilityRepository;
import co.ehealth.platform.pharmacy.stock.ChangedFields;
import co.ehealth.platform.pharmacy.stock.PharmacyValidationException;
import co.ehealth.platform.pharmacy.stock.StaleRecordException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

// Adds, edits, switches off and on the pharmacy's suppliers (Pharmacy >
// Distributors > Suppliers). Every change is audited against the supplier
// and its clinic.
@Service
public class SupplierService {

    public static final int MAX_PAGE_SIZE = 100;
    // Stands in for "any clinic" in the search query, which cannot take a
    // null UUID.
    private static final UUID NO_CLINIC = new UUID(0, 0);

    private final PharmacySupplierRepository supplierRepository;
    private final PharmacySupplierProductRepository supplierProductRepository;
    private final DefaultSupplierRepository defaultSupplierRepository;
    private final FacilityRepository facilityRepository;
    private final SupplierDuplicateDetector duplicateDetector;
    private final AuditLogService auditLogService;
    private final Clock clock;

    public SupplierService(PharmacySupplierRepository supplierRepository,
                           PharmacySupplierProductRepository supplierProductRepository,
                           DefaultSupplierRepository defaultSupplierRepository, FacilityRepository facilityRepository,
                           SupplierDuplicateDetector duplicateDetector, AuditLogService auditLogService,
                           Clock clock) {
        this.supplierRepository = supplierRepository;
        this.supplierProductRepository = supplierProductRepository;
        this.defaultSupplierRepository = defaultSupplierRepository;
        this.facilityRepository = facilityRepository;
        this.duplicateDetector = duplicateDetector;
        this.auditLogService = auditLogService;
        this.clock = clock;
    }

    // Searches name, code, short name and main contact. clinicId narrows the
    // list to one clinic's suppliers.
    public Page<PharmacySupplier> search(String search, SupplierStatus status, UUID clinicId, int page, int size) {
        int boundedSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        String trimmedSearch = search == null ? "" : search.trim();
        // Asking for ARCHIVED explicitly is how the UI reaches merged-away
        // suppliers; the default list stays free of them.
        boolean includeMerged = status == SupplierStatus.ARCHIVED;
        return supplierRepository.search(trimmedSearch, status, includeMerged, clinicId == null,
                clinicId == null ? NO_CLINIC : clinicId, PageRequest.of(Math.max(page, 0), boundedSize));
    }

    // One grouped query for the whole page of suppliers instead of a count per row.
    public Map<UUID, Long> productCounts(Collection<UUID> supplierIds) {
        if (supplierIds.isEmpty()) {
            return Map.of();
        }
        return supplierProductRepository.countBySupplierIds(supplierIds).stream()
                .collect(Collectors.toMap(PharmacySupplierProductRepository.ProductCount::supplierId,
                        PharmacySupplierProductRepository.ProductCount::productCount));
    }

    public PharmacySupplier get(UUID supplierId) {
        return supplierRepository.findById(supplierId).orElseThrow(SupplierNotFoundException::new);
    }

    /** Whether a code or email is already used by another supplier (the screens' live check). */
    public Availability availability(String code, String email, UUID exceptSupplierId) {
        String cleanCode = SupplierRules.text(code, 30, "supplier code");
        String cleanEmail = SupplierRules.text(email, 200, "email");
        return new Availability(cleanCode != null && codeTaken(cleanCode, exceptSupplierId),
                cleanEmail != null && emailTaken(cleanEmail, exceptSupplierId));
    }

    public record Availability(boolean codeTaken, boolean emailTaken) {
    }

    @Transactional
    public PharmacySupplier create(SupplierDetails details, boolean confirmDistinct, UUID actorUserId) {
        SupplierDetails clean = SupplierRules.clean(details);
        requireClinic(clean.facilityId());
        requireUnique(clean, null);
        rejectDuplicate(clean.name(), supplierRepository.findAll(), confirmDistinct);
        PharmacySupplier supplier = supplierRepository.save(new PharmacySupplier(clean, actorUserId, clock.instant()));
        auditLogService.append(actorUserId, clean.facilityId(), "SUPPLIER_CREATED", "PharmacySupplier",
                supplier.getId().toString(), null, AuditDetails.of(snapshot(clean)));
        return supplier;
    }

    // Saves the whole form. The name duplicate check only runs when the
    // normalised name really changes, so fixing a typo in the phone number
    // never trips over the supplier's own record. active switches the
    // supplier off (Inactive) or on again; null leaves it as it is.
    @Transactional
    public PharmacySupplier update(UUID supplierId, SupplierDetails details, Boolean active, boolean confirmDistinct,
                                   Long expectedVersion, UUID actorUserId) {
        PharmacySupplier supplier = get(supplierId);
        StaleRecordException.check(expectedVersion, supplier.getVersion(), "supplier");
        SupplierDetails clean = SupplierRules.clean(details);
        requireClinic(clean.facilityId());
        requireUnique(clean, supplierId);
        if (!SupplierNameKey.of(clean.name()).equals(supplier.getNameKey())) {
            List<PharmacySupplier> others = supplierRepository.findAll().stream()
                    .filter(other -> !other.getId().equals(supplierId))
                    .toList();
            rejectDuplicate(clean.name(), others, confirmDistinct);
        }
        Object[] before = snapshot(supplier.details());
        Object[] after = snapshot(clean);
        if (!Arrays.equals(before, after)) {
            supplier.apply(clean, clock.instant());
            supplierRepository.save(supplier);
            ChangedFields changes = ChangedFields.between(before, after, "name");
            auditLogService.append(actorUserId, clean.facilityId(), "SUPPLIER_UPDATED", "PharmacySupplier",
                    supplierId.toString(), changes.before(), changes.after());
        }
        if (active != null && active != supplier.isActive()) {
            return active ? reactivate(supplierId, actorUserId) : archive(supplierId, actorUserId);
        }
        return supplier;
    }

    // An inactive supplier cannot be ordered from or received from, and stops
    // being any clinic's default supplier.
    @Transactional
    public PharmacySupplier archive(UUID supplierId, UUID actorUserId) {
        PharmacySupplier supplier = get(supplierId);
        if (!supplier.isActive()) {
            return supplier;
        }
        supplier.archive(clock.instant());
        PharmacySupplier saved = supplierRepository.save(supplier);
        List<DefaultSupplier> defaults = defaultSupplierRepository.findBySupplierId(supplierId);
        defaultSupplierRepository.deleteAll(defaults);
        auditLogService.append(actorUserId, supplier.getFacilityId(), "SUPPLIER_ARCHIVED", "PharmacySupplier",
                supplierId.toString(), null, AuditDetails.of("name", supplier.getName(), "noLongerDefaultFor",
                        defaults.isEmpty() ? null : clinicNames(defaults.stream().map(DefaultSupplier::getFacilityId)
                                .toList())));
        return saved;
    }

    @Transactional
    public PharmacySupplier reactivate(UUID supplierId, UUID actorUserId) {
        PharmacySupplier supplier = get(supplierId);
        if (supplier.wasMerged()) {
            throw new InvalidSupplierStateException("\"" + supplier.getName()
                    + "\" was merged into another supplier and can't be made active again. Use the supplier it was merged into.");
        }
        if (supplier.isActive()) {
            return supplier;
        }
        supplier.reactivate(clock.instant());
        PharmacySupplier saved = supplierRepository.save(supplier);
        auditLogService.append(actorUserId, supplier.getFacilityId(), "SUPPLIER_REACTIVATED", "PharmacySupplier",
                supplierId.toString(), null, AuditDetails.of("name", supplier.getName()));
        return saved;
    }

    String clinicName(UUID facilityId) {
        return facilityId == null ? null
                : facilityRepository.findById(facilityId).map(Facility::getName).orElse(null);
    }

    private String clinicNames(List<UUID> facilityIds) {
        return facilityRepository.findAllById(facilityIds).stream().map(Facility::getName).sorted()
                .collect(Collectors.joining(", "));
    }

    private void requireClinic(UUID facilityId) {
        if (!facilityRepository.existsById(facilityId)) {
            throw new PharmacyValidationException("That clinic no longer exists. Choose another clinic.");
        }
    }

    private void requireUnique(SupplierDetails details, UUID exceptSupplierId) {
        if (codeTaken(details.code(), exceptSupplierId)) {
            throw new PharmacyValidationException("Supplier code " + details.code()
                    + " already exists. Please use a unique code.");
        }
        if (emailTaken(details.email(), exceptSupplierId)) {
            throw new PharmacyValidationException("Supplier email " + details.email() + " already exists.");
        }
    }

    private boolean codeTaken(String code, UUID exceptSupplierId) {
        return supplierRepository.findByCodeIgnoreCase(code).stream()
                .anyMatch(other -> !other.getId().equals(exceptSupplierId));
    }

    // A supplier merged into another no longer counts.
    private boolean emailTaken(String email, UUID exceptSupplierId) {
        return supplierRepository.findByEmailIgnoreCase(email).stream()
                .anyMatch(other -> !other.getId().equals(exceptSupplierId) && !other.wasMerged());
    }

    // Every detail in words for the audit trail. The bank account number is
    // masked to its last four digits.
    private Object[] snapshot(SupplierDetails d) {
        return new Object[] {"name", d.name(), "clinic", clinicName(d.facilityId()), "code", d.code(),
                "shortName", d.shortName(), "type", d.type() == null ? null : d.type().name(),
                "contactName", d.contactName(), "phone", d.phone(), "email", d.email(), "fax", d.fax(),
                "generalAddress", d.address(AddressKind.GENERAL).oneLine(),
                "physicalAddress", d.address(AddressKind.PHYSICAL).oneLine(),
                "paymentAddress", d.address(AddressKind.PAYMENT).oneLine(),
                "bankName", d.bankName(), "bankBranch", d.bankBranch(),
                "bankAccountNumber", masked(d.bankAccountNumber()), "bankAccountType", d.bankAccountType(),
                "ediEnabled", d.ediEnabled(), "notes", d.notes()};
    }

    private static String masked(String accountNumber) {
        if (accountNumber == null) {
            return null;
        }
        return accountNumber.length() <= 4 ? "••••" : "••••" + accountNumber.substring(accountNumber.length() - 4);
    }

    private void rejectDuplicate(String name, Collection<PharmacySupplier> existingSuppliers,
                                 boolean confirmDistinct) {
        duplicateDetector.findMatch(SupplierNameKey.of(name), existingSuppliers).ifPresent(match -> {
            boolean clientConfirmedItIsDifferent = match.similar() && confirmDistinct;
            if (!clientConfirmedItIsDifferent) {
                throw new DuplicateSupplierException(match.supplier().getId(), match.supplier().getName(),
                        match.similar());
            }
        });
    }
}
