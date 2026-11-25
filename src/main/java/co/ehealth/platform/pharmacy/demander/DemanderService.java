package co.ehealth.platform.pharmacy.demander;

import co.ehealth.platform.core.audit.AuditDetails;
import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.facility.FacilityRepository;
import co.ehealth.platform.pharmacy.stock.ChangedFields;
import co.ehealth.platform.pharmacy.stock.PharmacyValidationException;
import co.ehealth.platform.pharmacy.stock.StaleRecordException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.Arrays;
import java.util.UUID;

// Adds, edits and switches off and on the clinics' demanders (Pharmacy >
// Distributors > Demanders). The code is handed out on save. Every change is
// audited against the demander and its clinic.
@Service
public class DemanderService {

    private final DemanderRepository demanderRepository;
    private final CostCentreRepository costCentreRepository;
    private final CostCentreService costCentreService;
    private final FacilityRepository facilityRepository;
    private final DemanderQuery query;
    private final AuditLogService auditLogService;
    private final Clock clock;

    public DemanderService(DemanderRepository demanderRepository, CostCentreRepository costCentreRepository,
                           CostCentreService costCentreService, FacilityRepository facilityRepository,
                           DemanderQuery query,
                           AuditLogService auditLogService, Clock clock) {
        this.demanderRepository = demanderRepository;
        this.costCentreRepository = costCentreRepository;
        this.costCentreService = costCentreService;
        this.facilityRepository = facilityRepository;
        this.query = query;
        this.auditLogService = auditLogService;
        this.clock = clock;
    }

    public Demander get(UUID id) {
        return demanderRepository.findById(id)
                .orElseThrow(() -> new DemanderNotFoundException());
    }

    @Transactional
    public Demander create(DemanderDetails details, UUID actorUserId) {
        DemanderDetails clean = check(DemanderRules.clean(details), null, null);
        String code = String.format("DM%04d", demanderRepository.nextCodeNumber());
        Demander demander = demanderRepository.save(new Demander(code, clean, actorUserId, clock.instant()));
        auditLogService.append(actorUserId, clean.facilityId(), "DEMANDER_CREATED", "Demander",
                demander.getId().toString(), null, AuditDetails.of(snapshot(code, clean)));
        return demander;
    }

    // Saves the whole form; nothing changed writes nothing.
    @Transactional
    public Demander update(UUID id, DemanderDetails details, Long expectedVersion, UUID actorUserId) {
        Demander demander = get(id);
        StaleRecordException.check(expectedVersion, demander.getVersion(), "demander");
        DemanderDetails clean = check(DemanderRules.clean(details), id, demander.details().costCentreId());
        Object[] before = snapshot(demander.getCode(), demander.details());
        Object[] after = snapshot(demander.getCode(), clean);
        if (!Arrays.equals(before, after)) {
            demander.apply(clean, clock.instant());
            demanderRepository.save(demander);
            ChangedFields changes = ChangedFields.between(before, after, "code", "name");
            auditLogService.append(actorUserId, clean.facilityId(), "DEMANDER_UPDATED", "Demander", id.toString(),
                    changes.before(), changes.after());
        }
        return demander;
    }

    // Tshwane deletes; here a demander is switched off so what was issued to
    // it stays traceable, and can be switched on again.
    @Transactional
    public Demander setActive(UUID id, boolean active, UUID actorUserId) {
        Demander demander = get(id);
        if (demander.isActive() == active) {
            return demander;
        }
        demander.setActive(active, clock.instant());
        demanderRepository.save(demander);
        auditLogService.append(actorUserId, demander.getFacilityId(),
                active ? "DEMANDER_REACTIVATED" : "DEMANDER_DEACTIVATED", "Demander", id.toString(), null,
                AuditDetails.of("code", demander.getCode(), "name", demander.getName()));
        return demander;
    }

    // The checks that need the database: the clinic exists, the store, cost
    // centre and head of unit belong to it, and the name is not already used
    // there. currentCostCentreId is the account an edited demander already
    // has, which may have been switched off since.
    private DemanderDetails check(DemanderDetails d, UUID exceptId, UUID currentCostCentreId) {
        if (!facilityRepository.existsById(d.facilityId())) {
            throw new PharmacyValidationException("That clinic no longer exists. Please select another clinic.");
        }
        if (!query.storeBelongs(d.storeLocationId(), d.facilityId())) {
            throw new PharmacyValidationException("Please select a store of this clinic.");
        }
        checkCostCentre(d, currentCostCentreId);
        if (d.headUserId() != null && !query.worksAt(d.headUserId(), d.facilityId())) {
            throw new PharmacyValidationException("The head of unit must be an active staff member of this clinic.");
        }
        boolean nameTaken = demanderRepository.findByFacilityIdAndNameIgnoreCase(d.facilityId(), d.name()).stream()
                .anyMatch(other -> !other.getId().equals(exceptId));
        if (nameTaken) {
            throw new PharmacyValidationException("There is already a demander called \"" + d.name()
                    + "\" at this clinic.");
        }
        return d;
    }

    // Requisitions are charged to the cost centre, so it is required unless
    // the clinic says otherwise (Tshwane's "Requires Cost Center / Account",
    // on by default). It must be one of the clinic's accounts and switched on,
    // unless it is the one the demander already has.
    private void checkCostCentre(DemanderDetails d, UUID currentCostCentreId) {
        if (d.costCentreId() == null) {
            if (costCentreService.requiresCostCentre(d.facilityId())) {
                throw new PharmacyValidationException("Please select a cost centre.");
            }
            return;
        }
        CostCentre costCentre = costCentreRepository.findById(d.costCentreId()).orElse(null);
        if (costCentre == null || !costCentre.getFacilityId().equals(d.facilityId())) {
            throw new PharmacyValidationException("Please select a cost centre of this clinic.");
        }
        if (!costCentre.isActive() && !costCentre.getId().equals(currentCostCentreId)) {
            throw new PharmacyValidationException("That account is switched off. Please select another cost centre.");
        }
    }

    // Every detail in words for the audit trail.
    private Object[] snapshot(String code, DemanderDetails d) {
        DemanderQuery.Names names = query.names(d);
        return new Object[] {"code", code, "name", d.name(), "clinic", names.clinic(), "unitType", name(d.unitType()),
                "description", d.description(), "type", name(d.type()), "accountNumber", d.accountNumber(),
                "authority", name(d.authority()), "level", d.level(), "store", names.store(), "bedCount", d.bedCount(),
                "dispensing", d.dispensing(), "useMax", d.useMax(), "contactName", d.contactName(),
                "phone", d.phone(), "fax", d.fax(), "email", d.email(), "serviceBeds", d.serviceBeds(),
                "inPatients", d.inPatients(), "outPatients", d.outPatients(), "population", d.population(),
                "pp", d.pp(), "lt", d.lt(), "costCentre", names.costCentre(), "headOfUnit", names.headName(),
                "ipRanges", String.join(", ", d.ipRanges()), "restrictItems", d.restrictItems(),
                "allowUrgent", d.allowUrgent(), "requireAuthorisation", d.requireAuthorisation(),
                "transfersBetween", d.transfersBetween(), "roomStock", d.roomStock(),
                "requisitionFrequency", name(d.requisitionFrequency()), "requisitionDay", name(d.requisitionDay()),
                "maxRequisitionValue", d.maxRequisitionValue() == null ? null : d.maxRequisitionValue().toPlainString(),
                "notes", d.notes()};
    }

    private static String name(Enum<?> value) {
        return value == null ? null : value.name();
    }
}
