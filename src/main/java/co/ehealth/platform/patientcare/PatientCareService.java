package co.ehealth.platform.patientcare;

import co.ehealth.platform.appointment.AppointmentStaffRepository;
import co.ehealth.platform.appointment.AppointmentStaffRepository.StaffOption;
import co.ehealth.platform.core.audit.AuditDetails;
import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.core.tenant.ModuleCode;
import co.ehealth.platform.identity.PermissionLevel;
import co.ehealth.platform.identity.ClinicalRoles;
import co.ehealth.platform.identity.PermissionService;
import co.ehealth.platform.visit.ConsultationRoom;
import co.ehealth.platform.visit.ConsultationRoomRepository;
import co.ehealth.platform.visit.ServiceStream;
import co.ehealth.platform.visit.ServiceStreamService;
import co.ehealth.platform.visit.ServiceSubStream;
import co.ehealth.platform.visit.Visit;
import co.ehealth.platform.visit.VisitNotFoundException;
import co.ehealth.platform.visit.VisitRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

// Clinical Services -> Patient Care: who is seeing the patient on a visit and
// what the visit is classified as (stream + reasons). The classifications
// decide which consultation forms the visit gets.
@Service
public class PatientCareService {

    private final VisitRepository visitRepository;
    private final VisitClassificationRepository classificationRepository;
    private final ServiceStreamService streamService;
    private final ConsultationRoomRepository roomRepository;
    private final AppointmentStaffRepository clinicalStaff;
    private final AuditLogService auditLogService;
    private final PermissionService permissionService;
    private final Clock clock;

    public PatientCareService(VisitRepository visitRepository, VisitClassificationRepository classificationRepository,
                              ServiceStreamService streamService, ConsultationRoomRepository roomRepository,
                              AppointmentStaffRepository clinicalStaff, AuditLogService auditLogService,
                              PermissionService permissionService, Clock clock) {
        this.visitRepository = visitRepository;
        this.classificationRepository = classificationRepository;
        this.streamService = streamService;
        this.roomRepository = roomRepository;
        this.clinicalStaff = clinicalStaff;
        this.auditLogService = auditLogService;
        this.permissionService = permissionService;
        this.clock = clock;
    }

    // subStreamId/subStreamName are null for a stream that has no reasons.
    public record ClassificationView(UUID id, String streamCode, String streamName, String streamColour,
                                     UUID subStreamId, String subStreamName) {
    }

    // allocation: the stream and sub-stream reception chose on Add New Visit,
    // which the classifications start from (as in Tshwane) until the
    // clinician saves their own. id is null: it isn't a saved classification.
    public record CareView(UUID visitId, String consultationRoomName, UUID clinicianUserId, String clinicianName,
                           List<ClassificationView> classifications, ClassificationView allocation) {
    }

    // One stream of the dialog with the reasons ticked under it.
    public record ClassificationInput(String streamCode, List<UUID> subStreamIds) {
    }

    @Transactional(readOnly = true)
    public CareView get(UUID visitId) {
        permissionService.requireAccess(ModuleCode.RECQ, PermissionLevel.VIEW);
        return view(findVisit(visitId));
    }

    // The clinical staff of a clinic, for the Clinician list.
    @Transactional(readOnly = true)
    public List<StaffOption> clinicians(UUID facilityId) {
        permissionService.requireAccess(ModuleCode.RECQ, PermissionLevel.VIEW);
        return clinicalStaff.findAvailable(facilityId);
    }

    @Transactional
    public CareView assignClinician(UUID visitId, UUID clinicianUserId, UUID staffUserId) {
        requireClinician();
        Visit visit = findVisit(visitId);
        if (clinicianUserId != null && clinicalStaff.findAvailable(visit.getFacilityId()).stream()
                .noneMatch(option -> option.getId().equals(clinicianUserId))) {
            throw new InvalidPatientCareException("Choose a clinician who works at this clinic.");
        }
        if (!Objects.equals(visit.getClinicianUserId(), clinicianUserId)) {
            UUID before = visit.getClinicianUserId();
            visit.assignClinician(clinicianUserId);
            visitRepository.save(visit);
            auditLogService.append(staffUserId, visit.getFacilityId(), "VISIT_CLINICIAN_ASSIGNED", "Visit",
                    visit.getId().toString(), AuditDetails.of("clinician", before),
                    AuditDetails.of("clinician", clinicianUserId));
        }
        return view(visit);
    }

    // Makes the visit's classifications exactly what the dialog holds: new
    // ones are added, ones no longer listed are removed, the rest stay as
    // they are (keeping who added them and when). Only what is being added is
    // checked against Settings, so a classification whose stream or reason
    // has since been switched off can stay on the visit.
    @Transactional
    public CareView setClassifications(UUID visitId, List<ClassificationInput> inputs, UUID staffUserId) {
        requireClinician();
        Visit visit = findVisit(visitId);
        List<VisitClassification> existing = classificationRepository.findByVisitIdOrderByAddedAtAscIdAsc(visitId);
        Set<Key> current = existing.stream().map(Key::of).collect(Collectors.toSet());

        Set<Key> wanted = new LinkedHashSet<>();
        for (ClassificationInput input : inputs == null ? List.<ClassificationInput>of() : inputs) {
            List<UUID> reasons = input.subStreamIds() == null ? List.of()
                    : input.subStreamIds().stream().filter(Objects::nonNull).distinct().toList();
            if (reasons.isEmpty()) {
                wanted.add(new Key(input.streamCode(), null));
            } else {
                reasons.forEach(reason -> wanted.add(new Key(input.streamCode(), reason)));
            }
        }

        Instant now = clock.instant();
        List<VisitClassification> added = new ArrayList<>();
        for (Key key : wanted) {
            if (!current.contains(key)) {
                ServiceStream stream = streamService.requireActive(key.streamCode());
                if (key.subStreamId() == null && streamHasReasons(stream)) {
                    throw new InvalidPatientCareException("Choose at least one reason for " + stream.getName() + ".");
                }
                streamService.requireSubStreamFor(stream, key.subStreamId());
                added.add(new VisitClassification(visitId, stream.getCode(), key.subStreamId(), staffUserId, now));
            }
        }
        List<VisitClassification> removed = existing.stream().filter(c -> !wanted.contains(Key.of(c))).toList();
        if (added.isEmpty() && removed.isEmpty()) {
            return view(visit);
        }
        classificationRepository.deleteAll(removed);
        classificationRepository.flush();
        classificationRepository.saveAll(added);
        auditLogService.append(staffUserId, visit.getFacilityId(), "VISIT_CLASSIFICATIONS_CHANGED", "Visit",
                visit.getId().toString(), AuditDetails.of("classifications", labels(current)),
                AuditDetails.of("classifications", labels(wanted)));
        return view(visit);
    }

    private record Key(String streamCode, UUID subStreamId) {
        static Key of(VisitClassification c) {
            return new Key(c.getStreamCode(), c.getSubStreamId());
        }
    }

    private boolean streamHasReasons(ServiceStream stream) {
        return streamService.list(true).stream().filter(v -> v.stream().getCode().equals(stream.getCode()))
                .anyMatch(v -> v.subStreams().stream().anyMatch(ServiceSubStream::isActive));
    }

    private List<String> labels(Set<Key> keys) {
        Map<UUID, String> reasonNames = reasonNames();
        return keys.stream().map(k -> k.subStreamId() == null ? k.streamCode()
                : k.streamCode() + ": " + reasonNames.getOrDefault(k.subStreamId(), k.subStreamId().toString())).sorted().toList();
    }

    private Map<UUID, String> reasonNames() {
        return streamService.list(true).stream().flatMap(v -> v.subStreams().stream())
                .collect(Collectors.toMap(ServiceSubStream::getId, ServiceSubStream::getName));
    }

    private CareView view(Visit visit) {
        Map<String, ServiceStream> streams = streamService.list(true).stream()
                .map(ServiceStreamService.StreamView::stream)
                .collect(Collectors.toMap(ServiceStream::getCode, Function.identity()));
        Map<UUID, String> reasonNames = reasonNames();
        List<ClassificationView> classifications = classificationRepository
                .findByVisitIdOrderByAddedAtAscIdAsc(visit.getId()).stream()
                .map(c -> new ClassificationView(c.getId(), c.getStreamCode(), streams.get(c.getStreamCode()).getName(),
                        streams.get(c.getStreamCode()).getColour(), c.getSubStreamId(),
                        c.getSubStreamId() == null ? null : reasonNames.get(c.getSubStreamId())))
                .toList();
        String roomName = visit.getConsultationRoomId() == null ? null
                : roomRepository.findById(visit.getConsultationRoomId()).map(ConsultationRoom::getName).orElse(null);
        String clinicianName = visit.getClinicianUserId() == null ? null
                : clinicalStaff.findNames(List.of(visit.getClinicianUserId())).stream().findFirst()
                        .map(StaffOption::getName).orElse(null);
        ServiceStream allocated = streams.get(visit.getServiceStream());
        ClassificationView allocation = allocated == null ? null : new ClassificationView(null, allocated.getCode(),
                allocated.getName(), allocated.getColour(), visit.getSubStreamId(),
                visit.getSubStreamId() == null ? null : reasonNames.get(visit.getSubStreamId()));
        return new CareView(visit.getId(), roomName, visit.getClinicianUserId(), clinicianName, classifications,
                allocation);
    }

    private void requireClinician() {
        permissionService.requireAccess(ModuleCode.RECQ, PermissionLevel.MANAGE);
        permissionService.requireAnyRole(ClinicalRoles.NAMES, ClinicalRoles.DENIED_MESSAGE);
    }

    // A visit with no clinician yet gets the clinician who records on it, if
    // they work at the visit's clinic (as Tshwane fills in the logged-in
    // clinician). Never replaces someone already chosen.
    @Transactional
    public void assignIfUnassigned(Visit visit, UUID staffUserId) {
        if (visit.getClinicianUserId() != null || staffUserId == null
                || clinicalStaff.findAvailable(visit.getFacilityId()).stream()
                .noneMatch(option -> option.getId().equals(staffUserId))) {
            return;
        }
        visit.assignClinician(staffUserId);
        visitRepository.save(visit);
        auditLogService.append(staffUserId, visit.getFacilityId(), "VISIT_CLINICIAN_ASSIGNED", "Visit",
                visit.getId().toString(), AuditDetails.of("clinician", null),
                AuditDetails.of("clinician", staffUserId, "how", "recorded on the visit"));
    }

    private Visit findVisit(UUID visitId) {
        return visitRepository.findById(visitId).orElseThrow(VisitNotFoundException::new);
    }
}
