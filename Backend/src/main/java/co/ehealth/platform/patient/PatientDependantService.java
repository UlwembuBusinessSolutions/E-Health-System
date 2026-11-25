package co.ehealth.platform.patient;

import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.core.tenant.ModuleCode;
import co.ehealth.platform.identity.PermissionLevel;
import co.ehealth.platform.identity.PermissionService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

// Patient Registration -> Dependants (V65): the people who depend on the
// patient, captured at registration ("Does the patient have any
// dependants?") and added or removed later from the patient's record.
@Service
public class PatientDependantService {

    static final int MAX_DEPENDANTS = 10;
    private static final int MAX_AGE = 120;

    private final PatientDependantRepository dependantRepository;
    private final PatientRepository patientRepository;
    private final PermissionService permissionService;
    private final AuditLogService auditLogService;
    private final Clock clock;

    public PatientDependantService(PatientDependantRepository dependantRepository, PatientRepository patientRepository,
                                   PermissionService permissionService, AuditLogService auditLogService, Clock clock) {
        this.dependantRepository = dependantRepository;
        this.patientRepository = patientRepository;
        this.permissionService = permissionService;
        this.auditLogService = auditLogService;
        this.clock = clock;
    }

    // What the desk captures. With an SA ID number the date of birth comes
    // from it; otherwise from dateOfBirth, or failing that from ageYears (an
    // estimate). All three may be missing.
    public record DependantInput(String firstName, String lastName, String idNumber, LocalDate dateOfBirth,
                                 Integer ageYears, DependantRelationship relationship, String relationshipOther,
                                 String dependantCode) {
    }

    // Runs inside the registration's own transaction (PatientRegistrationService),
    // so a refused dependant undoes the whole registration.
    void createAtRegistration(UUID patientId, List<DependantInput> inputs, UUID userId) {
        List<DependantInput> list = inputs == null ? List.of() : inputs;
        if (list.size() > MAX_DEPENDANTS) {
            throw new InvalidPatientDetailsException("A patient can have at most " + MAX_DEPENDANTS + " dependants.");
        }
        Instant now = clock.instant();
        Set<String> codes = new HashSet<>();
        for (DependantInput input : list) {
            PatientDependant dependant = toDependant(patientId, input, now, userId);
            if (dependant.getDependantCode() != null && !codes.add(dependant.getDependantCode())) {
                throw duplicateCode(dependant.getDependantCode());
            }
            dependantRepository.save(dependant);
        }
    }

    public List<PatientDependant> list(UUID patientId) {
        permissionService.requireAccess(ModuleCode.PREG, PermissionLevel.VIEW);
        requirePatient(patientId);
        return dependantRepository.findByPatientIdOrderByCreatedAtAsc(patientId);
    }

    @Transactional
    public PatientDependant add(UUID patientId, DependantInput input, UUID userId) {
        permissionService.requireAccess(ModuleCode.PREG, PermissionLevel.MANAGE);
        Patient patient = requirePatient(patientId);
        if (patient.isArchived()) {
            throw new InvalidPatientDetailsException("This patient's record is archived.");
        }
        if (dependantRepository.countByPatientId(patientId) >= MAX_DEPENDANTS) {
            throw new InvalidPatientDetailsException("A patient can have at most " + MAX_DEPENDANTS + " dependants.");
        }
        PatientDependant dependant = toDependant(patientId, input, clock.instant(), userId);
        if (dependant.getDependantCode() != null
                && dependantRepository.existsByPatientIdAndDependantCode(patientId, dependant.getDependantCode())) {
            throw duplicateCode(dependant.getDependantCode());
        }
        PatientDependant saved = dependantRepository.save(dependant);
        auditLogService.append(userId, null, "PATIENT_DEPENDANT_ADDED", "Patient", patientId.toString(), null, null);
        return saved;
    }

    @Transactional
    public void remove(UUID patientId, UUID dependantId, UUID userId) {
        permissionService.requireAccess(ModuleCode.PREG, PermissionLevel.MANAGE);
        PatientDependant dependant = dependantRepository.findById(dependantId)
                .filter(d -> d.getPatientId().equals(patientId))
                .orElseThrow(() -> new InvalidPatientDetailsException("That dependant isn't on this patient's record."));
        dependantRepository.delete(dependant);
        auditLogService.append(userId, null, "PATIENT_DEPENDANT_REMOVED", "Patient", patientId.toString(), null, null);
    }

    public LocalDate today() {
        return LocalDate.ofInstant(clock.instant(), ZoneId.of("Africa/Johannesburg"));
    }

    private PatientDependant toDependant(UUID patientId, DependantInput input, Instant now, UUID userId) {
        if (input == null || !StringUtils.hasText(input.firstName()) || !StringUtils.hasText(input.lastName())
                || input.relationship() == null) {
            throw new InvalidPatientDetailsException("Each dependant needs a name, surname and relationship.");
        }
        String firstName = input.firstName().trim();
        String lastName = input.lastName().trim();
        checkLength(firstName, 100, "Dependant's name");
        checkLength(lastName, 100, "Dependant's surname");

        String other = StringUtils.hasText(input.relationshipOther()) ? input.relationshipOther().trim() : null;
        if (input.relationship() == DependantRelationship.OTHER) {
            if (other == null) {
                throw new InvalidPatientDetailsException("Say how " + firstName + " is related to the patient.");
            }
            checkLength(other, 60, "Relationship");
        } else {
            other = null;
        }

        LocalDate today = today();
        String idNumber = StringUtils.hasText(input.idNumber()) ? input.idNumber().replaceAll("\\s", "") : null;
        LocalDate dateOfBirth;
        boolean estimated = false;
        if (idNumber != null) {
            try {
                dateOfBirth = SouthAfricanIdNumber.parse(idNumber).dateOfBirth();
            } catch (InvalidIdNumberException e) {
                throw new InvalidPatientDetailsException(firstName + "'s ID number isn't a valid South African ID number.");
            }
        } else if (input.dateOfBirth() != null) {
            dateOfBirth = input.dateOfBirth();
            if (dateOfBirth.isAfter(today) || dateOfBirth.isBefore(today.minusYears(MAX_AGE))) {
                throw new InvalidPatientDetailsException(firstName + "'s date of birth isn't possible.");
            }
        } else if (input.ageYears() != null) {
            if (input.ageYears() < 0 || input.ageYears() > MAX_AGE) {
                throw new InvalidPatientDetailsException(firstName + "'s age must be between 0 and " + MAX_AGE + ".");
            }
            dateOfBirth = today.minusYears(input.ageYears());
            estimated = true;
        } else {
            dateOfBirth = null;
        }

        String code = StringUtils.hasText(input.dependantCode()) ? input.dependantCode().trim() : null;
        if (code != null && !code.matches("^\\d{1,3}$")) {
            throw new InvalidPatientDetailsException("A dependant code is 1 to 3 digits, for example 01.");
        }
        return new PatientDependant(patientId, firstName, lastName, idNumber, dateOfBirth, estimated,
                input.relationship(), other, code, now, userId);
    }

    private static InvalidPatientDetailsException duplicateCode(String code) {
        return new InvalidPatientDetailsException("Dependant code " + code + " is already used by another of the "
                + "patient's dependants.");
    }

    private static void checkLength(String value, int max, String label) {
        if (value != null && value.length() > max) {
            throw new InvalidPatientDetailsException(label + " can be at most " + max + " characters.");
        }
    }

    private Patient requirePatient(UUID patientId) {
        return patientRepository.findById(patientId).orElseThrow(PatientNotFoundException::new);
    }
}
