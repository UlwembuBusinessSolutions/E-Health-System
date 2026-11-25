package co.ehealth.platform.patientcare;

import co.ehealth.platform.consultation.AllergyStatus;
import co.ehealth.platform.core.audit.AuditDetails;
import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.core.tenant.ModuleCode;
import co.ehealth.platform.diagnosis.Diagnosis;
import co.ehealth.platform.diagnosis.DiagnosisRepository;
import co.ehealth.platform.facility.Facility;
import co.ehealth.platform.facility.FacilityRepository;
import co.ehealth.platform.identity.ClinicalRoles;
import co.ehealth.platform.identity.PermissionLevel;
import co.ehealth.platform.identity.PermissionService;
import co.ehealth.platform.identity.User;
import co.ehealth.platform.identity.UserRepository;
import co.ehealth.platform.patient.Patient;
import co.ehealth.platform.patient.PatientService;
import co.ehealth.platform.patientcare.ClinicalFormCatalog.Field;
import co.ehealth.platform.patientcare.ClinicalFormCatalog.FieldType;
import co.ehealth.platform.patientcare.ClinicalFormCatalog.Form;
import co.ehealth.platform.patientcare.ConsultationFormCatalog.FormDef;
import co.ehealth.platform.patientcare.ConsultationFormCatalog.Item;
import co.ehealth.platform.patientcare.ConsultationFormCatalog.Layout;
import co.ehealth.platform.patientcare.ConsultationFormCatalog.SectionDef;
import co.ehealth.platform.patientcare.PatientCareService.CareView;
import co.ehealth.platform.patientcare.PatientCareService.ClassificationView;
import co.ehealth.platform.triage.TriageAssessment;
import co.ehealth.platform.triage.TriageAssessmentRepository;
import co.ehealth.platform.visit.Visit;
import co.ehealth.platform.visit.VisitNotFoundException;
import co.ehealth.platform.visit.VisitRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.Period;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

// Patient Care -> Consultation (Tshwane's Outpatients consultation forms):
// which forms a visit gets, what is recorded on their sub-forms, every earlier
// version of it, and the progress notes that put the visit's record together.
//
// Which forms: each of the visit's classifications (or, before the clinician
// classifies the visit, the stream reception chose) opens the forms linked to
// it (consultation_form_links) that are for the patient's age and sex on the
// day of the visit; a classification that opens none gets the general
// consultation form, so a visit always has somewhere to record.
//
// Saving: a sub-form shared by several forms is recorded once per visit. A
// save names the version it was based on; if someone saved in between it is
// refused (409) rather than overwriting what they recorded. Every save is kept.
@Service
public class ConsultationFormService {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

    private final ConsultationFormCatalog catalog;
    private final ClinicalFormCatalog formEngine;
    private final ConsultationSectionRecordRepository recordRepository;
    private final ConsultationSectionVersionRepository versionRepository;
    private final ConsultationFormLinkRepository linkRepository;
    private final ConsultationSignatureRepository signatureRepository;
    private final PatientCareService careService;
    private final VisitRepository visitRepository;
    private final PatientService patientService;
    private final UserRepository userRepository;
    private final DiagnosisRepository diagnosisRepository;
    private final TriageAssessmentRepository vitalsRepository;
    private final FacilityRepository facilityRepository;
    private final AuditLogService auditLogService;
    private final PermissionService permissionService;
    private final Clock clock;

    public ConsultationFormService(ConsultationFormCatalog catalog, ClinicalFormCatalog formEngine,
                                   ConsultationSectionRecordRepository recordRepository,
                                   ConsultationSectionVersionRepository versionRepository,
                                   ConsultationFormLinkRepository linkRepository,
                                   ConsultationSignatureRepository signatureRepository, PatientCareService careService,
                                   VisitRepository visitRepository, PatientService patientService,
                                   UserRepository userRepository, DiagnosisRepository diagnosisRepository,
                                   TriageAssessmentRepository vitalsRepository, FacilityRepository facilityRepository,
                                   AuditLogService auditLogService, PermissionService permissionService, Clock clock) {
        this.catalog = catalog;
        this.formEngine = formEngine;
        this.recordRepository = recordRepository;
        this.versionRepository = versionRepository;
        this.linkRepository = linkRepository;
        this.signatureRepository = signatureRepository;
        this.careService = careService;
        this.visitRepository = visitRepository;
        this.patientService = patientService;
        this.userRepository = userRepository;
        this.diagnosisRepository = diagnosisRepository;
        this.vitalsRepository = vitalsRepository;
        this.facilityRepository = facilityRepository;
        this.auditLogService = auditLogService;
        this.permissionService = permissionService;
        this.clock = clock;
    }

    // ---------------------------------------------------------------- views

    // A form item as the screen draws it: a sub-form (section) or something
    // already on the record (view), with its title.
    public record ItemView(String section, String view, String title) {
    }

    // classifications: the "Stream · Reason" labels that opened the form.
    public record FormView(String code, String title, Layout layout, Map<String, List<ItemView>> steps,
                           List<ItemView> items, List<String> notYetAvailable, List<String> classifications) {
    }

    // general: no form of its own for this patient, so the general form.
    public record ClassificationForms(String label, List<String> formCodes, boolean general) {
    }

    public record SectionView(String code, String title, boolean shared, Form form) {
    }

    // signedVersion: the latest version of it a clinician signed (0: never
    // signed); the current version is signed when the two are equal.
    public record RecordView(String sectionCode, String formCode, int version, Map<String, Object> answers,
                             Map<String, Object> summary, String recordedByName, Instant recordedAt,
                             Instant firstRecordedAt, int signedVersion) {
    }

    public record SignatureView(UUID id, String signerName, String designation, String sancNumber,
                                String hpcsaNumber, Instant signedAt, int sectionsSigned) {
        static SignatureView of(ConsultationSignature s) {
            return new SignatureView(s.getId(), s.getSignerName(), s.getDesignation(), s.getSancNumber(),
                    s.getHpcsaNumber(), s.getSignedAt(), s.getSections().size());
        }
    }

    // fromAllocation: the visit has no classifications yet, so the forms come
    // from the stream reception chose.
    // What a sub-form said at the patient's most recent earlier visit that
    // recorded it: shown beside the new visit's form, and the clinician can
    // start from it ("Start from last visit"). Read-only here.
    public record PreviousView(String sectionCode, UUID visitId, String visitNumber, Instant visitDateTime,
                               Map<String, Object> answers, Map<String, Object> summary, String recordedByName,
                               Instant recordedAt, boolean signed) {
    }

    // The patient's most recent earlier visit with consultation notes.
    public record LastVisit(UUID visitId, String visitNumber, Instant visitDateTime, String clinicName,
                            int sectionsRecorded) {
    }

    // unsigned: sub-forms whose current version no one has signed.
    // canSign: this clinician may sign now (registration number, something to sign).
    // cannotSignReason: why not, when they are a clinician who can't yet.
    public record VisitForms(UUID visitId, UUID patientId, boolean fromAllocation,
                             List<ClassificationForms> classifications, List<FormView> forms,
                             Map<String, SectionView> sections, List<RecordView> records,
                             String vitals, String allergies, List<SignatureView> signatures, int unsigned,
                             boolean canSign, String cannotSignReason, Map<String, PreviousView> previous,
                             LastVisit lastVisit) {
    }

    public record VersionView(int version, String formCode, Map<String, Object> answers, Map<String, Object> summary,
                              String recordedByName, Instant recordedAt, String changeReason) {
    }

    // ------------------------------------------------------------ the forms

    @Transactional(readOnly = true)
    public VisitForms forVisit(UUID visitId, UUID staffUserId) {
        permissionService.requireAccess(ModuleCode.RECQ, PermissionLevel.VIEW);
        Visit visit = findVisit(visitId);
        Patient patient = patientService.get(visit.getPatientId());
        Plan plan = plan(visit, patient);
        Map<String, SectionView> sections = new LinkedHashMap<>();
        for (FormView form : plan.forms()) {
            for (ItemView item : itemsOf(form)) {
                if (item.section() != null) {
                    SectionDef def = catalog.section(item.section());
                    sections.putIfAbsent(def.code(), new SectionView(def.code(), def.title(),
                            Boolean.TRUE.equals(def.shared()), ConsultationFormCatalog.asForm(def)));
                }
            }
        }
        List<ConsultationSectionRecord> records = recordRepository.findByVisitIdOrderByFirstRecordedAtAsc(visitId);
        List<ConsultationSignature> signatures = signatureRepository.findByVisitIdOrderBySignedAtAsc(visitId);
        Map<String, Integer> signed = signedVersions(signatures);
        int unsigned = (int) records.stream().filter(r -> signed.getOrDefault(r.getSectionCode(), 0) < r.getVersion()).count();
        String cannotSign = cannotSignReason(staffUserId, records, signatures);
        TriageAssessment vitals = latestVitals(visitId);
        Earlier earlier = earlier(visit, sections.keySet());
        return new VisitForms(visit.getId(), patient.getId(), plan.fromAllocation(), plan.classifications(),
                plan.forms(), sections, recordViews(records, signed), vitalsText(vitals), allergiesText(vitals),
                signatures.stream().map(SignatureView::of).toList(), unsigned, cannotSign == null,
                cannotSign, earlier.previous(), earlier.lastVisit());
    }

    private record Earlier(Map<String, PreviousView> previous, LastVisit lastVisit) {
    }

    // The patient's earlier visits (before this one), newest first: the last
    // one with notes, and for each of this visit's sub-forms what it said the
    // last time it was recorded.
    private Earlier earlier(Visit visit, Set<String> sectionCodes) {
        List<ConsultationSectionRecord> all = recordRepository.findByPatientIdOrderByRecordedAtDesc(visit.getPatientId())
                .stream().filter(r -> !r.getVisitId().equals(visit.getId())).toList();
        if (all.isEmpty()) {
            return new Earlier(Map.of(), null);
        }
        Map<UUID, Visit> visits = visitRepository.findAllById(all.stream().map(ConsultationSectionRecord::getVisitId)
                        .collect(Collectors.toSet())).stream()
                .filter(v -> v.getVisitDateTime().isBefore(visit.getVisitDateTime()))
                .collect(Collectors.toMap(Visit::getId, v -> v));
        List<ConsultationSectionRecord> before = all.stream().filter(r -> visits.containsKey(r.getVisitId()))
                .sorted(Comparator.comparing((ConsultationSectionRecord r) -> visits.get(r.getVisitId()).getVisitDateTime())
                        .thenComparing(ConsultationSectionRecord::getRecordedAt).reversed())
                .toList();
        if (before.isEmpty()) {
            return new Earlier(Map.of(), null);
        }
        Map<UUID, Map<String, Integer>> signedByVisit = new HashMap<>();
        Map<UUID, String> names = names(before.stream().map(ConsultationSectionRecord::getRecordedByUserId).toList());
        Map<String, PreviousView> previous = new LinkedHashMap<>();
        for (ConsultationSectionRecord r : before) {
            if (!sectionCodes.contains(r.getSectionCode()) || previous.containsKey(r.getSectionCode())) {
                continue;
            }
            Visit v = visits.get(r.getVisitId());
            int signedVersion = signedByVisit.computeIfAbsent(v.getId(),
                    id -> signedVersions(signatureRepository.findByVisitIdOrderBySignedAtAsc(id)))
                    .getOrDefault(r.getSectionCode(), 0);
            previous.put(r.getSectionCode(), new PreviousView(r.getSectionCode(), v.getId(), v.getVisitNumber(),
                    v.getVisitDateTime(), r.getAnswers(), r.getSummary(), names.get(r.getRecordedByUserId()),
                    r.getRecordedAt(), signedVersion >= r.getVersion()));
        }
        Visit last = visits.get(before.get(0).getVisitId());
        String clinic = facilityRepository.findById(last.getFacilityId()).map(Facility::getName).orElse(null);
        int count = (int) before.stream().filter(r -> r.getVisitId().equals(last.getId())).count();
        return new Earlier(previous, new LastVisit(last.getId(), last.getVisitNumber(), last.getVisitDateTime(), clinic, count));
    }

    // The latest signed version of each sub-form.
    private static Map<String, Integer> signedVersions(List<ConsultationSignature> signatures) {
        Map<String, Integer> signed = new HashMap<>();
        for (ConsultationSignature signature : signatures) {
            for (Map<String, Object> one : signature.getSections()) {
                signed.merge(String.valueOf(one.get("sectionCode")), ((Number) one.get("version")).intValue(), Math::max);
            }
        }
        return signed;
    }

    // Null when this staff member can sign the notes now.
    private String cannotSignReason(UUID staffUserId, List<ConsultationSectionRecord> records,
                                    List<ConsultationSignature> signatures) {
        User user = staffUserId == null ? null : userRepository.findById(staffUserId).orElse(null);
        if (user == null || !permissionService.hasAnyRole(ClinicalRoles.NAMES)) {
            return "Only a clinician can sign the consultation notes.";
        }
        if (blank(user.getSancNumber()) && blank(user.getHpcsaNumber())) {
            return "Your SANC or HPCSA number isn't on your staff record, so you can't sign yet.";
        }
        if (records.isEmpty()) {
            return "Record something on the forms first.";
        }
        Map<String, Integer> mine = signedVersions(signatures.stream()
                .filter(s -> s.getSignedByUserId().equals(staffUserId)).toList());
        if (records.stream().allMatch(r -> mine.getOrDefault(r.getSectionCode(), 0) >= r.getVersion())) {
            return "You've already signed everything recorded so far.";
        }
        return null;
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private record Plan(boolean fromAllocation, List<ClassificationForms> classifications, List<FormView> forms) {
    }

    private Plan plan(Visit visit, Patient patient) {
        CareView care = careService.get(visit.getId());
        boolean fromAllocation = care.classifications().isEmpty();
        List<ClassificationView> classifications = fromAllocation
                ? (care.allocation() == null ? List.of() : List.of(care.allocation()))
                : care.classifications();
        LocalDate onTheDay = visitDay(visit);
        int age = Period.between(patient.getDateOfBirth(), onTheDay).getYears();
        int months = (int) Period.between(patient.getDateOfBirth(), onTheDay).toTotalMonths();

        List<ConsultationFormLink> links = linkRepository.findByStreamCodeInOrderBySortOrderAsc(
                classifications.stream().map(ClassificationView::streamCode).distinct().toList());
        Map<String, List<String>> formClassifications = new LinkedHashMap<>();
        List<ClassificationForms> perClassification = new ArrayList<>();
        for (ClassificationView c : classifications) {
            String label = c.subStreamName() == null ? c.streamName() : c.streamName() + " · " + c.subStreamName();
            List<String> codes = links.stream()
                    .filter(l -> l.getStreamCode().equals(c.streamCode())
                            && (l.getSubStreamId() == null || l.getSubStreamId().equals(c.subStreamId())))
                    .map(ConsultationFormLink::getFormCode)
                    .filter(catalog::hasForm)
                    .filter(code -> catalog.isFor(catalog.form(code), age, months, patient.getGender()))
                    .distinct()
                    .toList();
            boolean general = codes.isEmpty();
            List<String> opened = general ? List.of(ConsultationFormCatalog.GENERAL_FORM) : codes;
            opened.forEach(code -> formClassifications.computeIfAbsent(code, k -> new ArrayList<>()).add(label));
            perClassification.add(new ClassificationForms(label, opened, general));
        }
        List<FormView> forms = formClassifications.entrySet().stream()
                .map(e -> view(catalog.form(e.getKey()), e.getValue()))
                .toList();
        return new Plan(fromAllocation, perClassification, forms);
    }

    private FormView view(FormDef form, List<String> classifications) {
        Function<List<Item>, List<ItemView>> items = list -> list.stream()
                .map(i -> new ItemView(i.section(), i.view(),
                        i.section() != null ? catalog.section(i.section()).title()
                                : "ALLERGIES".equals(i.view()) ? "Allergies" : "Vital signs"))
                .toList();
        Map<String, List<ItemView>> steps = null;
        if (form.layout() == Layout.SOAP) {
            steps = new LinkedHashMap<>();
            for (String step : ConsultationFormCatalog.STEPS) {
                steps.put(step, items.apply(form.steps().getOrDefault(step, List.of())));
            }
        }
        return new FormView(form.code(), form.title(), form.layout(), steps,
                form.layout() == Layout.LIST ? items.apply(form.items()) : null,
                form.notYetAvailable() == null ? List.of() : form.notYetAvailable(), classifications);
    }

    private static List<ItemView> itemsOf(FormView form) {
        if (form.layout() == Layout.LIST) {
            return form.items();
        }
        return form.steps().values().stream().flatMap(List::stream).toList();
    }

    // --------------------------------------------------------------- saving

    @Transactional
    public RecordView save(UUID visitId, String sectionCode, String formCode, Map<String, Object> answers,
                           Integer baseVersion, String changeReason, UUID staffUserId) {
        permissionService.requireAccess(ModuleCode.RECQ, PermissionLevel.MANAGE);
        permissionService.requireAnyRole(ClinicalRoles.NAMES, ClinicalRoles.DENIED_MESSAGE);
        Visit visit = findVisit(visitId);
        Patient patient = patientService.get(visit.getPatientId());
        if (patient.isArchived()) {
            throw new InvalidPatientCareException(patient.getFirstName() + " " + patient.getLastName()
                    + "'s record is archived.");
        }
        FormView form = plan(visit, patient).forms().stream().filter(f -> f.code().equals(formCode)).findFirst()
                .orElseThrow(() -> new InvalidPatientCareException(
                        "That form isn't one of this visit's forms. Check the visit's classifications."));
        if (!catalog.form(formCode).hasSection(sectionCode)) {
            throw new InvalidPatientCareException("That isn't part of " + form.title() + ".");
        }
        SectionDef section = catalog.section(sectionCode);
        LocalDate today = LocalDate.now(clock.withZone(zoneOf(visit)));
        int age = Period.between(patient.getDateOfBirth(), today).getYears();
        int months = (int) Period.between(patient.getDateOfBirth(), today).toTotalMonths();
        Map<String, Object> clean = formEngine.validate(ConsultationFormCatalog.asForm(section), age, months,
                patient.getGender(), answers, today);
        addDiagnosisDetails(section, clean);
        Map<String, Object> summary = summary(section, clean);

        ConsultationSectionRecord record = recordRepository.findForUpdate(visitId, sectionCode).orElse(null);
        int current = record == null ? 0 : record.getVersion();
        Map<String, Integer> signed = signedVersions(signatureRepository.findByVisitIdOrderBySignedAtAsc(visitId));
        if (record != null && clean.equals(record.getAnswers())) {
            return recordViews(List.of(record), signed).get(0); // nothing changed (a second click): no new version
        }
        if (baseVersion == null || baseVersion != current) {
            throw conflict(record, section, zoneOf(visit));
        }
        // Changing what a clinician signed is an amendment: it needs a reason.
        String reason = null;
        if (record != null && signed.getOrDefault(sectionCode, 0) >= current) {
            reason = changeReason == null ? "" : changeReason.trim();
            if (reason.isEmpty()) {
                throw new InvalidPatientCareException(section.title()
                        + " was signed. Give the reason for the change; the signed version is kept.");
            }
            if (reason.length() > 500) {
                throw new InvalidPatientCareException("The reason for the change can be at most 500 characters.");
            }
        }
        Instant now = clock.instant();
        if (record == null) {
            record = new ConsultationSectionRecord(visitId, patient.getId(), sectionCode, now);
        }
        record.record(formCode, clean, summary, staffUserId, now);
        try {
            record = recordRepository.saveAndFlush(record);
        } catch (DataIntegrityViolationException e) {
            // Saved for the first time by someone else at the same moment.
            throw new ConsultationSectionConflictException("Someone else has just saved " + section.title()
                    + " for this visit. Close it and open it again to see what they recorded.");
        }
        versionRepository.save(new ConsultationSectionVersion(record, reason));
        careService.assignIfUnassigned(visit, staffUserId);
        auditLogService.append(staffUserId, visit.getFacilityId(), reason == null ? "CONSULTATION_FORM_SAVED"
                        : "CONSULTATION_FORM_AMENDED", "ConsultationSectionRecord", record.getId().toString(), null,
                AuditDetails.of("form", formCode, "section", sectionCode, "version", record.getVersion(),
                        "visitNumber", visit.getVisitNumber(), "patient", patient.getId().toString()));
        return recordViews(List.of(record), signed).get(0);
    }

    private ConsultationSectionConflictException conflict(ConsultationSectionRecord record, SectionDef section, ZoneId zone) {
        if (record == null) {
            return new ConsultationSectionConflictException(section.title()
                    + " was removed while you had it open. Close it and open it again.");
        }
        String who = userRepository.findById(record.getRecordedByUserId())
                .map(u -> u.getFirstName() + " " + u.getLastName()).orElse("Someone");
        return new ConsultationSectionConflictException(who + " saved " + section.title() + " at "
                + TIME.format(record.getRecordedAt().atZone(zone))
                + " after you opened it. Close it and open it again to see what they recorded, then make your change.");
    }

    // Diagnoses are stored with their code and name from the catalogue, not
    // as the browser sent them.
    private void addDiagnosisDetails(SectionDef section, Map<String, Object> clean) {
        for (Field field : section.fields()) {
            if (field.type() != FieldType.DIAGNOSES || !(clean.get(field.key()) instanceof List<?> picked)) {
                continue;
            }
            Set<UUID> ids = picked.stream().map(p -> UUID.fromString(String.valueOf(((Map<?, ?>) p).get("diagnosisId"))))
                    .collect(Collectors.toCollection(LinkedHashSet::new));
            Map<UUID, Diagnosis> found = diagnosisRepository.findAllById(ids).stream()
                    .collect(Collectors.toMap(Diagnosis::getId, d -> d));
            List<Map<String, Object>> withDetails = new ArrayList<>();
            for (UUID id : ids) {
                Diagnosis d = found.get(id);
                if (d == null) {
                    throw new InvalidPatientCareException(field.label() + ": choose diagnoses from the list.");
                }
                Map<String, Object> one = new LinkedHashMap<>();
                one.put("diagnosisId", id.toString());
                one.put("code", d.getCode());
                one.put("name", d.getName());
                withDetails.add(one);
            }
            clean.put(field.key(), withDetails);
        }
    }

    // The answers in words, in the order of the sub-form.
    static Map<String, Object> summary(SectionDef section, Map<String, Object> answers) {
        List<Map<String, String>> items = new ArrayList<>();
        for (Field field : section.fields()) {
            Object value = answers.get(field.key());
            if (value != null) {
                items.add(Map.of("label", field.label(), "value", words(field, value)));
            }
        }
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("title", section.title());
        summary.put("items", items);
        return summary;
    }

    private static String words(Field field, Object value) {
        return switch (field.type()) {
            case YES_NO -> "YES".equals(value) ? "Yes" : "No";
            case CHOICE -> optionLabel(field, value);
            case MULTI -> ((Collection<?>) value).stream().map(v -> optionLabel(field, v)).collect(Collectors.joining(", "));
            case DATE -> DAY.format(LocalDate.parse(String.valueOf(value)));
            case DIAGNOSES -> ((Collection<?>) value).stream().map(v -> (Map<?, ?>) v)
                    .map(d -> Objects.toString(d.get("code"), "") + " " + Objects.toString(d.get("name"), ""))
                    .map(String::trim).collect(Collectors.joining("; "));
            case ROWS -> ((Collection<?>) value).stream().map(r -> (Map<?, ?>) r)
                    .map(row -> field.columns().stream().filter(c -> row.get(c.key()) != null)
                            .map(c -> c.label() + ": " + words(c, row.get(c.key())))
                            .collect(Collectors.joining("; ")))
                    .collect(Collectors.joining("\n"));
            default -> String.valueOf(value);
        };
    }

    private static String optionLabel(Field field, Object value) {
        return field.options().stream().filter(o -> o.value().equals(value)).map(ClinicalFormCatalog.Option::label)
                .findFirst().orElse(String.valueOf(value));
    }

    // -------------------------------------------------------------- signing

    // The clinician signs everything recorded on the visit's sub-forms as it
    // stands now: the signature keeps each sub-form's version and a hash of
    // what it said. Needs a professional registration (SANC or HPCSA).
    @Transactional
    public SignatureView sign(UUID visitId, UUID staffUserId) {
        permissionService.requireAccess(ModuleCode.RECQ, PermissionLevel.MANAGE);
        permissionService.requireAnyRole(ClinicalRoles.NAMES, ClinicalRoles.DENIED_MESSAGE);
        Visit visit = findVisit(visitId);
        List<ConsultationSectionRecord> records = recordRepository.findByVisitIdOrderByFirstRecordedAtAsc(visitId);
        List<ConsultationSignature> signatures = signatureRepository.findByVisitIdOrderBySignedAtAsc(visitId);
        String cannot = cannotSignReason(staffUserId, records, signatures);
        if (cannot != null) {
            throw new InvalidPatientCareException(cannot);
        }
        User user = userRepository.findById(staffUserId).orElseThrow();
        List<Map<String, Object>> covered = new ArrayList<>();
        StringBuilder content = new StringBuilder();
        records.stream().sorted(Comparator.comparing(ConsultationSectionRecord::getSectionCode)).forEach(r -> {
            Map<String, Object> one = new LinkedHashMap<>();
            one.put("sectionCode", r.getSectionCode());
            one.put("version", r.getVersion());
            covered.add(one);
            content.append(r.getSectionCode()).append('#').append(r.getVersion()).append('=')
                    .append(r.getSummary()).append('\n');
        });
        ConsultationSignature signature = signatureRepository.save(new ConsultationSignature(visitId, staffUserId,
                user.getFirstName() + " " + user.getLastName(), user.getDesignation(),
                blank(user.getSancNumber()) ? null : user.getSancNumber(),
                blank(user.getHpcsaNumber()) ? null : user.getHpcsaNumber(), covered, sha256(content.toString()),
                clock.instant()));
        careService.assignIfUnassigned(visit, staffUserId);
        auditLogService.append(staffUserId, visit.getFacilityId(), "CONSULTATION_NOTES_SIGNED", "Visit",
                visit.getId().toString(), null, AuditDetails.of("visitNumber", visit.getVisitNumber(),
                        "sections", covered.size(), "hash", signature.getContentHash()));
        return SignatureView.of(signature);
    }

    private static String sha256(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    // -------------------------------------------------------------- history

    @Transactional(readOnly = true)
    public List<VersionView> history(UUID visitId, String sectionCode) {
        permissionService.requireAccess(ModuleCode.RECQ, PermissionLevel.VIEW);
        findVisit(visitId);
        ConsultationSectionRecord record = recordRepository.findByVisitIdAndSectionCode(visitId, sectionCode)
                .orElse(null);
        if (record == null) {
            return List.of();
        }
        List<ConsultationSectionVersion> versions = versionRepository.findByRecordIdOrderByVersionDesc(record.getId());
        Map<UUID, String> names = names(versions.stream().map(ConsultationSectionVersion::getRecordedByUserId).toList());
        return versions.stream().map(v -> new VersionView(v.getVersion(), v.getFormCode(), v.getAnswers(),
                v.getSummary(), names.get(v.getRecordedByUserId()), v.getRecordedAt(), v.getChangeReason())).toList();
    }

    // ------------------------------------------------------- progress notes

    // signed: the version shown is signed. changeReason: why it was changed
    // after an earlier version was signed.
    public record NoteSection(String title, List<Map<String, String>> items, String recordedByName,
                              Instant recordedAt, int version, boolean signed, String changeReason) {
    }

    public record NoteGroup(String title, String classifications, List<NoteSection> sections) {
    }

    public record Signatory(String name, String designation, String sancNumber, String hpcsaNumber, Instant signedAt) {
    }

    public record ProgressNotes(String clinicName, String clinicAddress, String clinicPhone, String visitNumber,
                                String visitDate, String patientName, String mpiNumber, String age, String sex,
                                String clinicianName, List<String> classifications, String vitals, String allergies,
                                List<String> diagnoses, List<NoteGroup> groups, List<Signatory> signatories,
                                int unsigned, Instant printedAt) {
    }

    // The visit's record put together, form by form (Tshwane's "Show Progress
    // Notes"). Read from the summaries saved with each sub-form, so it reads
    // as it was recorded. A shared sub-form shows under the form it was
    // recorded from. Opening it is audited (it is the patient's record), so
    // this is not a read-only transaction: the audit row must be written.
    @Transactional
    public ProgressNotes progressNotes(UUID visitId, UUID staffUserId) {
        permissionService.requireAccess(ModuleCode.RECQ, PermissionLevel.VIEW);
        Visit visit = findVisit(visitId);
        Patient patient = patientService.get(visit.getPatientId());
        Plan plan = plan(visit, patient);
        List<ConsultationSectionRecord> records = recordRepository.findByVisitIdOrderByFirstRecordedAtAsc(visitId);
        Map<UUID, String> names = names(records.stream().map(ConsultationSectionRecord::getRecordedByUserId).toList());
        List<ConsultationSignature> signatures = signatureRepository.findByVisitIdOrderBySignedAtAsc(visitId);
        Map<String, Integer> signedVersions = signedVersions(signatures);
        Map<UUID, String> reasons = new HashMap<>();
        for (ConsultationSectionRecord r : records) {
            if (r.getVersion() > 1) {
                versionRepository.findByRecordIdOrderByVersionDesc(r.getId()).stream().findFirst()
                        .map(ConsultationSectionVersion::getChangeReason).ifPresent(reason -> reasons.put(r.getId(), reason));
            }
        }
        Function<ConsultationSectionRecord, NoteSection> note = r -> noteSection(r, names,
                signedVersions.getOrDefault(r.getSectionCode(), 0) >= r.getVersion(), reasons.get(r.getId()));
        Map<String, ConsultationSectionRecord> bySection = records.stream()
                .collect(Collectors.toMap(ConsultationSectionRecord::getSectionCode, r -> r, (a, b) -> a, LinkedHashMap::new));

        // Each record's form: the one it was last saved from if the visit still
        // has it, else the first of the visit's forms that uses the sub-form.
        Map<String, String> home = new LinkedHashMap<>();
        for (ConsultationSectionRecord r : records) {
            plan.forms().stream()
                    .filter(f -> f.code().equals(r.getFormCode()) && catalog.form(f.code()).hasSection(r.getSectionCode()))
                    .findFirst()
                    .or(() -> plan.forms().stream().filter(f -> catalog.form(f.code()).hasSection(r.getSectionCode())).findFirst())
                    .ifPresent(f -> home.put(r.getSectionCode(), f.code()));
        }
        Set<String> printed = new HashSet<>();
        List<NoteGroup> groups = new ArrayList<>();
        for (FormView form : plan.forms()) {
            List<NoteSection> sections = new ArrayList<>();
            for (ItemView item : itemsOf(form)) {
                ConsultationSectionRecord r = item.section() == null ? null : bySection.get(item.section());
                if (r != null && form.code().equals(home.get(r.getSectionCode())) && printed.add(r.getSectionCode())) {
                    sections.add(note.apply(r));
                }
            }
            if (!sections.isEmpty()) {
                groups.add(new NoteGroup(form.title(), String.join(", ", form.classifications()), sections));
            }
        }
        // Recorded on a form the visit no longer has (a classification taken
        // off afterwards): still part of the record.
        Map<String, List<NoteSection>> others = new LinkedHashMap<>();
        for (ConsultationSectionRecord r : records) {
            if (printed.add(r.getSectionCode())) {
                String title = catalog.hasForm(r.getFormCode()) ? catalog.form(r.getFormCode()).title() : r.getFormCode();
                others.computeIfAbsent(title, k -> new ArrayList<>()).add(note.apply(r));
            }
        }
        others.forEach((title, sections) -> groups.add(new NoteGroup(title, "", sections)));

        List<String> diagnoses = records.stream()
                .flatMap(r -> catalog.hasSection(r.getSectionCode())
                        ? catalog.section(r.getSectionCode()).fields().stream()
                        .filter(f -> f.type() == FieldType.DIAGNOSES && r.getAnswers().get(f.key()) instanceof List<?>)
                        .flatMap(f -> ((List<?>) r.getAnswers().get(f.key())).stream())
                        : java.util.stream.Stream.empty())
                .map(d -> (Map<?, ?>) d)
                .map(d -> (Objects.toString(d.get("code"), "") + " " + Objects.toString(d.get("name"), "")).trim())
                .distinct().toList();

        // The clinicians who signed, as they were when signing.
        List<Signatory> signatories = signatures.stream()
                .map(s -> new Signatory(s.getSignerName(), s.getDesignation(), s.getSancNumber(), s.getHpcsaNumber(),
                        s.getSignedAt()))
                .toList();
        int unsigned = (int) records.stream()
                .filter(r -> signedVersions.getOrDefault(r.getSectionCode(), 0) < r.getVersion()).count();

        Facility clinic = facilityRepository.findById(visit.getFacilityId()).orElse(null);
        String clinician = visit.getClinicianUserId() == null ? null
                : userRepository.findById(visit.getClinicianUserId()).map(u -> u.getFirstName() + " " + u.getLastName())
                .orElse(null);
        TriageAssessment vitals = latestVitals(visitId);
        auditLogService.append(staffUserId, visit.getFacilityId(), "PROGRESS_NOTES_VIEWED", "Visit",
                visit.getId().toString(), null, AuditDetails.of("visitNumber", visit.getVisitNumber(),
                        "patient", patient.getId().toString()));
        return new ProgressNotes(clinic == null ? null : clinic.getName(), clinic == null ? null : clinic.getAddress(),
                clinic == null ? null : clinic.getPhone(), visit.getVisitNumber(), DAY.format(visitDay(visit)),
                patient.getFirstName() + " " + patient.getLastName(), patient.getMpiNumber(),
                ageText(patient.getDateOfBirth(), visitDay(visit)),
                patient.getGender() == null ? null : patient.getGender().name(), clinician,
                plan.classifications().stream().map(ClassificationForms::label).toList(),
                vitalsText(vitals), allergiesText(vitals), diagnoses, groups, signatories, unsigned, clock.instant());
    }

    @SuppressWarnings("unchecked")
    private static NoteSection noteSection(ConsultationSectionRecord r, Map<UUID, String> names, boolean signed,
                                           String changeReason) {
        Object items = r.getSummary().get("items");
        return new NoteSection(String.valueOf(r.getSummary().get("title")),
                items instanceof List<?> list ? (List<Map<String, String>>) list : List.of(),
                names.get(r.getRecordedByUserId()), r.getRecordedAt(), r.getVersion(), signed, changeReason);
    }

    // ------------------------------------------------- the patient's record

    // signed: every part recorded is signed in its current version.
    public record VisitRecord(UUID visitId, String visitNumber, Instant visitDateTime, String clinicName,
                              int sectionsRecorded, Instant lastRecordedAt, List<String> sectionTitles, boolean signed) {
    }

    // The patient's visits with consultation forms recorded, newest first
    // (patient record -> Consultation notes).
    @Transactional(readOnly = true)
    public List<VisitRecord> forPatient(UUID patientId) {
        permissionService.requireAccess(ModuleCode.RECQ, PermissionLevel.VIEW);
        patientService.get(patientId);
        List<ConsultationSectionRecord> records = recordRepository.findByPatientIdOrderByRecordedAtDesc(patientId);
        Map<UUID, List<ConsultationSectionRecord>> byVisit = records.stream()
                .collect(Collectors.groupingBy(ConsultationSectionRecord::getVisitId, LinkedHashMap::new, Collectors.toList()));
        Map<UUID, Visit> visits = visitRepository.findAllById(byVisit.keySet()).stream()
                .collect(Collectors.toMap(Visit::getId, v -> v));
        Map<UUID, String> clinics = facilityRepository.findAllById(visits.values().stream().map(Visit::getFacilityId)
                .collect(Collectors.toSet())).stream().collect(Collectors.toMap(Facility::getId, Facility::getName));
        return byVisit.entrySet().stream()
                .filter(e -> visits.containsKey(e.getKey()))
                .map(e -> {
                    Visit v = visits.get(e.getKey());
                    List<ConsultationSectionRecord> rs = e.getValue();
                    Map<String, Integer> signedVersions = signedVersions(signatureRepository.findByVisitIdOrderBySignedAtAsc(v.getId()));
                    return new VisitRecord(v.getId(), v.getVisitNumber(), v.getVisitDateTime(),
                            clinics.get(v.getFacilityId()), rs.size(),
                            rs.stream().map(ConsultationSectionRecord::getRecordedAt).max(Comparator.naturalOrder()).orElse(null),
                            rs.stream().map(r -> String.valueOf(r.getSummary().get("title"))).toList(),
                            rs.stream().allMatch(r -> signedVersions.getOrDefault(r.getSectionCode(), 0) >= r.getVersion()));
                })
                .sorted(Comparator.comparing(VisitRecord::visitDateTime).reversed())
                .toList();
    }

    // -------------------------------------------------------------- helpers

    private Visit findVisit(UUID visitId) {
        return visitRepository.findById(visitId).orElseThrow(VisitNotFoundException::new);
    }

    private ZoneId zoneOf(Visit visit) {
        return facilityRepository.findById(visit.getFacilityId()).map(f -> ZoneId.of(f.getTimezone()))
                .orElse(ZoneId.of("Africa/Johannesburg"));
    }

    private LocalDate visitDay(Visit visit) {
        return visit.getVisitDateTime().atZone(zoneOf(visit)).toLocalDate();
    }

    private static String ageText(LocalDate dob, LocalDate on) {
        Period p = Period.between(dob, on);
        if (p.getYears() >= 2) {
            return p.getYears() + " years";
        }
        long months = p.toTotalMonths();
        return months >= 1 ? months + (months == 1 ? " month" : " months") : p.getDays() + (p.getDays() == 1 ? " day" : " days");
    }

    private TriageAssessment latestVitals(UUID visitId) {
        return vitalsRepository.findActiveOrderByObservedAtDesc(visitId).stream().findFirst().orElse(null);
    }

    private static String vitalsText(TriageAssessment v) {
        if (v == null) {
            return null;
        }
        List<String> parts = new ArrayList<>();
        if (v.getSystolicBp() != null && v.getDiastolicBp() != null) {
            parts.add("BP " + v.getSystolicBp() + "/" + v.getDiastolicBp() + " mmHg");
        }
        if (v.getHeartRate() != null) {
            parts.add("Pulse " + v.getHeartRate() + "/min");
        }
        if (v.getRespiratoryRate() != null) {
            parts.add("Resp. rate " + v.getRespiratoryRate() + "/min");
        }
        if (v.getTemperatureCelsius() != null) {
            parts.add("Temp. " + v.getTemperatureCelsius() + " °C");
        }
        if (v.getSpo2Percent() != null) {
            parts.add("SpO2 " + v.getSpo2Percent() + "%");
        }
        return parts.isEmpty() ? null : String.join(" · ", parts);
    }

    private static String allergiesText(TriageAssessment v) {
        if (v == null || v.getAllergyStatus() == null || v.getAllergyStatus() == AllergyStatus.UNKNOWN) {
            return "Not asked yet";
        }
        if (v.getAllergyStatus() == AllergyStatus.NONE_KNOWN) {
            return "No known allergies";
        }
        return v.getAllergies() == null || v.getAllergies().isBlank() ? "Has allergies (not described)" : v.getAllergies();
    }

    private Map<UUID, String> names(Collection<UUID> ids) {
        return userRepository.findAllById(new HashSet<>(ids)).stream()
                .collect(Collectors.toMap(User::getId, u -> u.getFirstName() + " " + u.getLastName()));
    }

    private List<RecordView> recordViews(List<ConsultationSectionRecord> records, Map<String, Integer> signed) {
        Map<UUID, String> names = names(records.stream().map(ConsultationSectionRecord::getRecordedByUserId).toList());
        return records.stream().map(r -> new RecordView(r.getSectionCode(), r.getFormCode(), r.getVersion(),
                r.getAnswers(), r.getSummary(), names.get(r.getRecordedByUserId()), r.getRecordedAt(),
                r.getFirstRecordedAt(), signed.getOrDefault(r.getSectionCode(), 0))).toList();
    }
}
