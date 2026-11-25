package co.ehealth.platform.patientcare;

import co.ehealth.platform.core.audit.AuditDetails;
import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.core.tenant.ModuleCode;
import co.ehealth.platform.identity.PermissionLevel;
import co.ehealth.platform.identity.ClinicalRoles;
import co.ehealth.platform.identity.PermissionService;
import co.ehealth.platform.identity.User;
import co.ehealth.platform.identity.UserRepository;
import co.ehealth.platform.patient.Patient;
import co.ehealth.platform.patient.PatientService;
import co.ehealth.platform.patientcare.ClinicalFormCatalog.Form;
import co.ehealth.platform.visit.Visit;
import co.ehealth.platform.visit.VisitNotFoundException;
import co.ehealth.platform.visit.VisitRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.Period;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

// The clinical forms of a patient (Patient Care -> First Visit, and the
// patient record's First visit tab): which forms the patient gets, their
// current answers, every earlier version, and saving a form.
@Service
public class ClinicalFormService {

    private final ClinicalFormCatalog catalog;
    private final ClinicalFormEntryRepository entryRepository;
    private final VisitRepository visitRepository;
    private final PatientService patientService;
    private final UserRepository userRepository;
    private final AuditLogService auditLogService;
    private final PermissionService permissionService;
    private final Clock clock;

    public ClinicalFormService(ClinicalFormCatalog catalog, ClinicalFormEntryRepository entryRepository,
                               VisitRepository visitRepository, PatientService patientService,
                               UserRepository userRepository, AuditLogService auditLogService,
                               PermissionService permissionService, Clock clock) {
        this.catalog = catalog;
        this.entryRepository = entryRepository;
        this.visitRepository = visitRepository;
        this.patientService = patientService;
        this.userRepository = userRepository;
        this.auditLogService = auditLogService;
        this.permissionService = permissionService;
        this.clock = clock;
    }

    public record EntryView(ClinicalFormEntry entry, String visitNumber, String recordedByName) {
    }

    // forms: the group's forms as this patient gets them (age and sex);
    // entries: the patient's current answers, one per form already filled in.
    public record PatientForms(List<Form> forms, List<EntryView> entries) {
    }

    @Transactional(readOnly = true)
    public PatientForms forPatient(UUID patientId, String group) {
        permissionService.requireAccess(ModuleCode.RECQ, PermissionLevel.VIEW);
        Patient patient = patientService.get(patientId);
        List<Form> forms = catalog.forPatient(group, ageOf(patient), patient.getGender());
        Set<String> codes = forms.stream().map(Form::code).collect(Collectors.toSet());
        List<ClinicalFormEntry> entries = entryRepository.findLatestPerForm(patientId).stream()
                .filter(e -> codes.contains(e.getFormCode())).toList();
        return new PatientForms(forms, views(entries));
    }

    // Every saved version of the form, newest first: what changed, when and by whom.
    @Transactional(readOnly = true)
    public List<EntryView> history(UUID patientId, String formCode) {
        permissionService.requireAccess(ModuleCode.RECQ, PermissionLevel.VIEW);
        catalog.get(formCode);
        return views(entryRepository.findByPatientIdAndFormCodeOrderByRecordedAtDesc(patientId, formCode));
    }

    // Saved during a visit (Patient Care): the entry records the visit.
    @Transactional
    public EntryView saveOnVisit(UUID visitId, String formCode, Map<String, Object> answers, UUID staffUserId) {
        Visit visit = visitRepository.findById(visitId).orElseThrow(VisitNotFoundException::new);
        return save(visit.getPatientId(), visit, formCode, answers, staffUserId);
    }

    // Updated from the patient record, outside a visit.
    @Transactional
    public EntryView saveOnRecord(UUID patientId, String formCode, Map<String, Object> answers, UUID staffUserId) {
        return save(patientId, null, formCode, answers, staffUserId);
    }

    private EntryView save(UUID patientId, Visit visit, String formCode, Map<String, Object> answers, UUID staffUserId) {
        permissionService.requireAccess(ModuleCode.RECQ, PermissionLevel.MANAGE);
        permissionService.requireAnyRole(ClinicalRoles.NAMES, ClinicalRoles.DENIED_MESSAGE);
        Patient patient = patientService.get(patientId);
        if (patient.isArchived()) {
            throw new InvalidPatientCareException(patient.getFirstName() + " " + patient.getLastName()
                    + "'s record is archived.");
        }
        Form form = catalog.get(formCode);
        Map<String, Object> clean = catalog.validate(form, ageOf(patient), patient.getGender(), answers,
                LocalDate.now(clock));
        ClinicalFormEntry entry = entryRepository.save(new ClinicalFormEntry(patient.getId(),
                visit == null ? null : visit.getId(), form.code(), clean, staffUserId, clock.instant()));
        auditLogService.append(staffUserId, visit == null ? null : visit.getFacilityId(), "CLINICAL_FORM_SAVED",
                "ClinicalFormEntry", entry.getId().toString(), null, AuditDetails.of("form", form.code(),
                        "patient", patient.getId().toString(), "visitNumber", visit == null ? null : visit.getVisitNumber()));
        return views(List.of(entry)).get(0);
    }

    private int ageOf(Patient patient) {
        return Period.between(patient.getDateOfBirth(), LocalDate.now(clock)).getYears();
    }

    private List<EntryView> views(List<ClinicalFormEntry> entries) {
        Map<UUID, String> names = userRepository
                .findAllById(entries.stream().map(ClinicalFormEntry::getRecordedByUserId).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(User::getId, u -> u.getFirstName() + " " + u.getLastName()));
        Map<UUID, String> visitNumbers = visitRepository
                .findAllById(entries.stream().map(ClinicalFormEntry::getVisitId).filter(Objects::nonNull)
                        .collect(Collectors.toSet())).stream()
                .filter(v -> v.getVisitNumber() != null)
                .collect(Collectors.toMap(Visit::getId, Visit::getVisitNumber));
        return entries.stream().map(e -> new EntryView(e, visitNumbers.get(e.getVisitId()),
                names.get(e.getRecordedByUserId()))).toList();
    }
}
