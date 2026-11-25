package co.ehealth.platform.patientcare;

import co.ehealth.platform.core.audit.AuditDetails;
import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.patientcare.ClinicalFormCatalog.Audience;
import co.ehealth.platform.patientcare.ConsultationFormCatalog.FormDef;
import co.ehealth.platform.visit.ServiceStreamService;
import co.ehealth.platform.visit.ServiceSubStreamRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

// Settings -> Streams: which consultation forms each stream reason opens
// (consultation_form_links). Admin only (/api/v1/admin/**).
@Service
public class ConsultationFormLinkService {

    private final ConsultationFormCatalog catalog;
    private final ConsultationFormLinkRepository linkRepository;
    private final ServiceStreamService streamService;
    private final ServiceSubStreamRepository subStreamRepository;
    private final AuditLogService auditLogService;

    public ConsultationFormLinkService(ConsultationFormCatalog catalog, ConsultationFormLinkRepository linkRepository,
                                       ServiceStreamService streamService, ServiceSubStreamRepository subStreamRepository,
                                       AuditLogService auditLogService) {
        this.catalog = catalog;
        this.linkRepository = linkRepository;
        this.streamService = streamService;
        this.subStreamRepository = subStreamRepository;
        this.auditLogService = auditLogService;
    }

    // forWhom: who the form is for, in words ("Women and girls 10 and over").
    public record FormOption(String code, String title, String forWhom) {
    }

    public record Link(String streamCode, UUID subStreamId, List<String> formCodes) {
    }

    public List<FormOption> catalogue() {
        List<FormOption> options = new ArrayList<>();
        for (FormDef form : catalog.forms()) {
            options.add(new FormOption(form.code(), form.title(), forWhom(form.audience())));
        }
        return options;
    }

    @Transactional(readOnly = true)
    public List<Link> links() {
        Map<String, Link> byKey = new LinkedHashMap<>();
        for (ConsultationFormLink l : linkRepository.findAllByOrderByStreamCodeAscSortOrderAsc()) {
            byKey.computeIfAbsent(l.getStreamCode() + "/" + l.getSubStreamId(),
                    k -> new Link(l.getStreamCode(), l.getSubStreamId(), new ArrayList<>())).formCodes().add(l.getFormCode());
        }
        return List.copyOf(byKey.values());
    }

    // Makes the forms of one reason (or of a stream without reasons) exactly
    // these, in this order. None: the reason gets the general consultation form.
    @Transactional
    public Link set(String streamCode, UUID subStreamId, List<String> formCodes, UUID staffUserId) {
        streamService.get(streamCode);
        if (subStreamId != null && subStreamRepository.findById(subStreamId)
                .filter(s -> s.getStreamCode().equals(streamCode)).isEmpty()) {
            throw new InvalidPatientCareException("That reason is not part of the stream.");
        }
        List<String> codes = new ArrayList<>(new LinkedHashSet<>(formCodes == null ? List.of() : formCodes));
        for (String code : codes) {
            if (!catalog.hasForm(code)) {
                throw new InvalidPatientCareException("There is no consultation form " + code + ".");
            }
        }
        List<ConsultationFormLink> current = linkRepository.findAllByOrderByStreamCodeAscSortOrderAsc().stream()
                .filter(l -> l.getStreamCode().equals(streamCode) && Objects.equals(l.getSubStreamId(), subStreamId))
                .toList();
        List<String> before = current.stream().map(ConsultationFormLink::getFormCode).toList();
        if (before.equals(codes)) {
            return new Link(streamCode, subStreamId, codes);
        }
        linkRepository.deleteAll(current);
        linkRepository.flush();
        for (int i = 0; i < codes.size(); i++) {
            linkRepository.save(new ConsultationFormLink(streamCode, subStreamId, codes.get(i), i + 1));
        }
        auditLogService.append(staffUserId, null, "CONSULTATION_FORM_LINKS_CHANGED", "ServiceStream", streamCode,
                AuditDetails.of("subStream", subStreamId, "forms", String.join(",", before)),
                AuditDetails.of("subStream", subStreamId, "forms", String.join(",", codes)));
        return new Link(streamCode, subStreamId, codes);
    }

    static String forWhom(Audience a) {
        if (a == null) {
            return "Everyone";
        }
        String who = a.sex() == null ? "" : switch (a.sex()) {
            case FEMALE -> "Women and girls";
            case MALE -> "Men and boys";
            default -> "";
        };
        String age;
        if (a.maxMonths() != null && a.minMonths() == null) {
            age = "under " + (a.maxMonths() + 1) + " months";
        } else if (a.minMonths() != null && a.maxAge() != null) {
            age = a.minMonths() + " months to " + a.maxAge() + " years";
        } else if (a.minAge() != null && a.maxAge() != null) {
            age = a.minAge() + " to " + a.maxAge() + " years";
        } else if (a.minAge() != null) {
            age = a.minAge() + " and over";
        } else if (a.maxAge() != null) {
            age = "under " + (a.maxAge() + 1);
        } else {
            age = "";
        }
        if (who.isEmpty()) {
            return age.isEmpty() ? "Everyone" : (age.startsWith("under") || age.contains("months") ? "Children " : "Ages ") + age;
        }
        return age.isEmpty() ? who : who + " " + age;
    }
}
