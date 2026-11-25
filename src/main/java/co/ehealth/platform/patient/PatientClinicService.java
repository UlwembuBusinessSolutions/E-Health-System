package co.ehealth.platform.patient;

import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.core.tenant.ModuleCode;
import co.ehealth.platform.facility.Facility;
import co.ehealth.platform.facility.FacilityNotFoundException;
import co.ehealth.platform.facility.FacilityRepository;
import co.ehealth.platform.facility.FacilityType;
import co.ehealth.platform.identity.PermissionLevel;
import co.ehealth.platform.identity.PermissionService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

// The clinics a patient attends (patient_clinics, V67): where they were
// registered, the other clinics they have been added to, and each clinic's
// paper file number. Also Add New Patient's "from another clinic?" lookup.
@Service
public class PatientClinicService {

    private static final String FILE_NUMBER = "^[A-Z0-9/-]{1,20}$";

    private final PatientClinicRepository clinicRepository;
    private final PatientRepository patientRepository;
    private final FacilityRepository facilityRepository;
    private final PermissionService permissionService;
    private final AuditLogService auditLogService;
    private final Clock clock;

    public PatientClinicService(PatientClinicRepository clinicRepository, PatientRepository patientRepository,
                                FacilityRepository facilityRepository, PermissionService permissionService,
                                AuditLogService auditLogService, Clock clock) {
        this.clinicRepository = clinicRepository;
        this.patientRepository = patientRepository;
        this.facilityRepository = facilityRepository;
        this.permissionService = permissionService;
        this.auditLogService = auditLogService;
        this.clock = clock;
    }

    public record ClinicView(UUID id, UUID facilityId, String facilityName, String fileNumber,
                             ClinicJoinedHow howJoined, Instant joinedAt) {
    }

    // A patient found by a search or lookup: where they were registered and
    // every clinic they attend.
    public record PatientWithClinics(Patient patient, ClinicView registeredAt, List<ClinicView> clinics) {
    }

    // How "Is the patient from another clinic?" looks them up: exact matches only.
    public enum LookupBy {
        ID_NUMBER, MPI_NUMBER, FILE_NUMBER, PASSPORT_NUMBER
    }

    // Registration: the clinic registering a new patient is their first
    // clinic. Runs inside the registration's own transaction
    // (PatientRegistrationService), so a taken file number undoes it all.
    void registerAt(UUID patientId, UUID facilityId, String fileNumber, UUID userId) {
        if (facilityId == null) {
            if (StringUtils.hasText(fileNumber)) {
                throw new InvalidPatientDetailsException("Choose the clinic the file number belongs to.");
            }
            return;
        }
        clinic(facilityId);
        String number = StringUtils.hasText(fileNumber) ? checkedFileNumber(facilityId, fileNumber) : null;
        clinicRepository.save(new PatientClinic(patientId, facilityId, number, ClinicJoinedHow.REGISTERED_HERE,
                clock.instant(), userId));
    }

    public List<ClinicView> list(UUID patientId) {
        permissionService.requireAccess(ModuleCode.PREG, PermissionLevel.VIEW);
        requirePatient(patientId);
        Map<UUID, String> names = facilityNames();
        return clinicRepository.findByPatientIdOrderByJoinedAtAsc(patientId).stream().map(c -> view(c, names))
                .toList();
    }

    // "Add to this clinic": a patient registered elsewhere starts attending
    // this clinic too (same patient, same MPI), with its file number if the
    // clinic has opened one. For a clinic they already attend without a file
    // number, this gives them one.
    @Transactional
    public ClinicView join(UUID patientId, UUID facilityId, String fileNumber, UUID userId) {
        permissionService.requireAccess(ModuleCode.PREG, PermissionLevel.MANAGE);
        Patient patient = requirePatient(patientId);
        if (patient.isArchived()) {
            throw new InvalidPatientDetailsException("This patient's record is archived.");
        }
        Facility facility = clinic(facilityId);
        boolean withFile = StringUtils.hasText(fileNumber);
        PatientClinic existing = clinicRepository.findByPatientIdAndFacilityId(patientId, facilityId).orElse(null);
        PatientClinic saved;
        if (existing == null) {
            String number = withFile ? checkedFileNumber(facilityId, fileNumber) : null;
            saved = clinicRepository.save(new PatientClinic(patientId, facilityId, number,
                    ClinicJoinedHow.FROM_ANOTHER_CLINIC, clock.instant(), userId));
            auditLogService.append(userId, facilityId, "PATIENT_JOINED_CLINIC", "Patient", patientId.toString(),
                    null, null);
        } else if (existing.getFileNumber() != null) {
            throw new InvalidPatientDetailsException(patient.getFirstName() + " " + patient.getLastName()
                    + " is already at " + facility.getName() + " (file " + existing.getFileNumber() + ").");
        } else if (!withFile) {
            throw new InvalidPatientDetailsException(patient.getFirstName() + " " + patient.getLastName()
                    + " is already at " + facility.getName() + ".");
        } else {
            existing.giveFileNumber(checkedFileNumber(facilityId, fileNumber));
            saved = clinicRepository.save(existing);
        }
        if (withFile) {
            auditLogService.append(userId, facilityId, "PATIENT_FILE_NUMBER_ADDED", "Patient", patientId.toString(),
                    null, null);
        }
        return view(saved, facilityNames());
    }

    // A visit was opened for the patient at this facility (a token at the
    // desk, "Start visit", a walk-in linked to their record, a transfer): if
    // it's a clinic or hospital they don't attend yet, add it to their clinics
    // (FIRST_VISIT, no file number yet). Runs inside the caller's transaction
    // and never fails it: pharmacies and stores are skipped, and a clinic
    // added a moment ago by another visit is left alone.
    public void recordVisit(UUID patientId, UUID facilityId, UUID userId) {
        if (patientId == null || facilityId == null) {
            return;
        }
        boolean clinic = facilityRepository.findById(facilityId)
                .map(f -> f.getType() == FacilityType.CLINIC || f.getType() == FacilityType.HOSPITAL)
                .orElse(false);
        if (!clinic) {
            return;
        }
        int added = clinicRepository.addIfAbsent(patientId, facilityId, ClinicJoinedHow.FIRST_VISIT.name(),
                clock.instant(), userId);
        if (added > 0) {
            auditLogService.append(userId, facilityId, "PATIENT_JOINED_CLINIC", "Patient", patientId.toString(),
                    null, null);
        }
    }

    public List<PatientWithClinics> lookup(LookupBy by, String value) {
        permissionService.requireAccess(ModuleCode.PREG, PermissionLevel.VIEW);
        String v = value == null ? "" : value.trim();
        if (v.isEmpty()) {
            return List.of();
        }
        List<Patient> found = switch (by) {
            case ID_NUMBER -> patientRepository.findByIdNumber(v.replaceAll("\\s", "")).stream().toList();
            case MPI_NUMBER -> patientRepository.findByMpiNumberIgnoreCase(v).stream().toList();
            case FILE_NUMBER -> {
                List<UUID> ids = clinicRepository.findByFileNumber(v.toUpperCase(Locale.ROOT)).stream()
                        .map(PatientClinic::getPatientId).distinct().toList();
                yield patientRepository.findAllById(ids);
            }
            case PASSPORT_NUMBER -> {
                Map<UUID, Patient> byId = new LinkedHashMap<>();
                patientRepository.findFirstByPassportNumberIgnoreCase(v).ifPresent(p -> byId.put(p.getId(), p));
                patientRepository.findFirstByAsylumNumberIgnoreCase(v).ifPresent(p -> byId.put(p.getId(), p));
                yield new ArrayList<>(byId.values());
            }
        };
        return describe(found);
    }

    // The patients a search found, with where they registered and every clinic they attend.
    public List<PatientWithClinics> describe(List<Patient> patients) {
        if (patients.isEmpty()) {
            return List.of();
        }
        Set<UUID> ids = patients.stream().map(Patient::getId).collect(Collectors.toSet());
        Map<UUID, String> names = facilityNames();
        Map<UUID, List<ClinicView>> byPatient = clinicRepository.findByPatientIdIn(ids).stream()
                .sorted(Comparator.comparing(PatientClinic::getJoinedAt))
                .collect(Collectors.groupingBy(PatientClinic::getPatientId, LinkedHashMap::new,
                        Collectors.mapping(c -> view(c, names), Collectors.toList())));
        return patients.stream().map(p -> {
            List<ClinicView> clinics = byPatient.getOrDefault(p.getId(), List.of());
            return new PatientWithClinics(p, registeredAt(clinics), clinics);
        }).toList();
    }

    // Who already has this file number at the clinic (the form's live check).
    public Patient fileNumberOwner(UUID facilityId, String fileNumber) {
        if (facilityId == null || !StringUtils.hasText(fileNumber)) {
            return null;
        }
        return clinicRepository.findByFacilityIdAndFileNumber(facilityId, fileNumber.trim().toUpperCase(Locale.ROOT))
                .flatMap(c -> patientRepository.findById(c.getPatientId())).orElse(null);
    }

    public static ClinicView registeredAt(List<ClinicView> clinics) {
        return clinics.stream().filter(c -> c.howJoined() == ClinicJoinedHow.REGISTERED_HERE).findFirst()
                .orElse(null);
    }

    private String checkedFileNumber(UUID facilityId, String fileNumber) {
        String number = fileNumber.trim().toUpperCase(Locale.ROOT);
        if (!number.matches(FILE_NUMBER)) {
            throw new InvalidPatientDetailsException(
                    "A file number is up to 20 letters, digits, / or -, for example 10234 or KP/10234.");
        }
        clinicRepository.findByFacilityIdAndFileNumber(facilityId, number).ifPresent(existing -> {
            Patient owner = patientRepository.findById(existing.getPatientId()).orElse(null);
            throw new InvalidPatientDetailsException("File number " + number + " is already used at this clinic"
                    + (owner == null ? "." : " by " + owner.getFirstName() + " " + owner.getLastName() + " (MPI "
                    + owner.getMpiNumber() + ")."));
        });
        return number;
    }

    // Patients attend, and keep paper files at, clinics and hospitals only: a
    // pharmacy or store never holds a patient file.
    private Facility clinic(UUID facilityId) {
        Facility facility = facilityRepository.findById(facilityId).orElseThrow(FacilityNotFoundException::new);
        if (facility.getType() != FacilityType.CLINIC && facility.getType() != FacilityType.HOSPITAL) {
            throw new InvalidPatientDetailsException(
                    facility.getName() + " is not a clinic or hospital, so it can't hold patient files.");
        }
        return facility;
    }

    private Map<UUID, String> facilityNames() {
        return facilityRepository.findAll().stream().collect(Collectors.toMap(Facility::getId, Facility::getName));
    }

    private static ClinicView view(PatientClinic c, Map<UUID, String> names) {
        return new ClinicView(c.getId(), c.getFacilityId(), names.get(c.getFacilityId()), c.getFileNumber(),
                c.getHowJoined(), c.getJoinedAt());
    }

    private Patient requirePatient(UUID patientId) {
        return patientRepository.findById(patientId).orElseThrow(PatientNotFoundException::new);
    }
}
