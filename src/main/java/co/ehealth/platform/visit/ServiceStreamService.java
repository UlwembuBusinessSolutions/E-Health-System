package co.ehealth.platform.visit;

import co.ehealth.platform.core.audit.AuditDetails;
import co.ehealth.platform.core.audit.AuditLogService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

// Settings -> Streams: the queue streams and their sub-streams (V70). Anyone
// signed in reads them (every reception and queue screen lists them); only an
// organisation administrator changes them (/api/v1/admin/**, SecurityConfig).
//
// A stream is never deleted, only switched off: visits and tickets keep
// pointing at it. A switched-off stream isn't offered for new visits or
// tickets, and tickets already waiting in it can still be called.
@Service
public class ServiceStreamService {

    static final int MAX_NAME = 80;
    static final int MAX_SUB_STREAM_NAME = 100;
    static final int MAX_DESCRIPTION = 120;

    private final ServiceStreamRepository streamRepository;
    private final ServiceSubStreamRepository subStreamRepository;
    private final AuditLogService auditLogService;
    private final Clock clock;

    public ServiceStreamService(ServiceStreamRepository streamRepository,
                                ServiceSubStreamRepository subStreamRepository, AuditLogService auditLogService,
                                Clock clock) {
        this.streamRepository = streamRepository;
        this.subStreamRepository = subStreamRepository;
        this.auditLogService = auditLogService;
        this.clock = clock;
    }

    public record StreamView(ServiceStream stream, List<ServiceSubStream> subStreams) {
    }

    // Every stream in its order, each with its sub-streams. Switched-off
    // streams and sub-streams are left out unless asked for (Settings shows
    // them so they can be switched back on).
    public List<StreamView> list(boolean includeInactive) {
        Map<String, List<ServiceSubStream>> subStreams = subStreamRepository
                .findAllByOrderByStreamCodeAscSortOrderAscNameAsc().stream()
                .filter(s -> includeInactive || s.isActive())
                .collect(Collectors.groupingBy(ServiceSubStream::getStreamCode));
        return streamRepository.findAllByOrderBySortOrderAscNameAsc().stream()
                .filter(s -> includeInactive || s.isActive())
                .map(s -> new StreamView(s, subStreams.getOrDefault(s.getCode(), List.of())))
                .toList();
    }

    public ServiceStream get(String code) {
        if (!StringUtils.hasText(code)) {
            throw new ServiceStreamNotFoundException();
        }
        return streamRepository.findById(code.trim()).orElseThrow(ServiceStreamNotFoundException::new);
    }

    // A stream a new visit or ticket can go into.
    public ServiceStream requireActive(String code) {
        if (!StringUtils.hasText(code)) {
            throw new InvalidServiceStreamException("Choose a stream.");
        }
        ServiceStream stream = streamRepository.findById(code.trim())
                .orElseThrow(() -> new InvalidServiceStreamException("That stream doesn't exist."));
        if (!stream.isActive()) {
            throw new InvalidServiceStreamException(stream.getName() + " is switched off in Settings.");
        }
        return stream;
    }

    // The sub-stream a new visit goes into: it must be one of the stream's
    // and switched on. A stream with sub-streams needs one chosen; a stream
    // without any takes none.
    public ServiceSubStream requireSubStreamFor(ServiceStream stream, UUID subStreamId) {
        if (subStreamId == null) {
            if (subStreamRepository.existsByStreamCodeAndActiveTrue(stream.getCode())) {
                throw new InvalidServiceStreamException("Choose the sub-stream for " + stream.getName() + ".");
            }
            return null;
        }
        ServiceSubStream subStream = subStreamRepository.findById(subStreamId)
                .orElseThrow(() -> new InvalidServiceStreamException("That sub-stream doesn't exist."));
        if (!subStream.getStreamCode().equals(stream.getCode())) {
            throw new InvalidServiceStreamException(subStream.getName() + " isn't a sub-stream of "
                    + stream.getName() + ".");
        }
        if (!subStream.isActive()) {
            throw new InvalidServiceStreamException(subStream.getName() + " is switched off in Settings.");
        }
        return subStream;
    }

    // The letter a new ticket in this stream gets.
    public String ticketLetter(String code) {
        return get(code).getTicketLetter();
    }

    public record StreamInput(String name, String description, String ticketLetter, String colour,
                              Integer sortOrder, Boolean active) {
    }

    @Transactional
    public ServiceStream create(StreamInput input, UUID staffUserId) {
        Instant now = clock.instant();
        String name = requireName(input.name(), MAX_NAME, "stream");
        String letter = normalizeLetter(input.ticketLetter());
        String colour = normalizeColour(input.colour());
        streamRepository.findByNameIgnoreCase(name).ifPresent(existing -> {
            throw new InvalidServiceStreamException(nameTakenMessage(existing));
        });
        requireLetterFree(letter, null);
        int sortOrder = input.sortOrder() != null ? input.sortOrder()
                : streamRepository.findAll().stream().mapToInt(ServiceStream::getSortOrder).max().orElse(0) + 1;
        ServiceStream stream = new ServiceStream(newCode(name), name, trimToNull(input.description(), MAX_DESCRIPTION),
                letter, colour, sortOrder, now);
        streamRepository.save(stream);
        auditLogService.append(staffUserId, null, "SERVICE_STREAM_CREATED", "ServiceStream", stream.getCode(), null,
                describe(stream));
        return stream;
    }

    @Transactional
    public ServiceStream update(String code, StreamInput input, UUID staffUserId) {
        ServiceStream stream = get(code);
        String before = describe(stream);
        String name = requireName(input.name(), MAX_NAME, "stream");
        String letter = normalizeLetter(input.ticketLetter());
        String colour = normalizeColour(input.colour());
        boolean active = input.active() == null ? stream.isActive() : input.active();
        streamRepository.findByNameIgnoreCase(name).filter(other -> !other.getCode().equals(stream.getCode()))
                .ifPresent(other -> {
                    throw new InvalidServiceStreamException(nameTakenMessage(other));
                });
        if (active) {
            requireLetterFree(letter, stream.getCode());
        } else if (stream.isActive() && streamRepository.findAll().stream()
                .filter(ServiceStream::isActive).count() == 1) {
            throw new InvalidServiceStreamException("Keep at least one stream switched on: every visit needs one.");
        }
        stream.update(name, trimToNull(input.description(), MAX_DESCRIPTION), letter, colour,
                input.sortOrder() == null ? stream.getSortOrder() : input.sortOrder(), active, clock.instant());
        streamRepository.save(stream);
        auditLogService.append(staffUserId, null, "SERVICE_STREAM_UPDATED", "ServiceStream", stream.getCode(), before,
                describe(stream));
        return stream;
    }

    public record SubStreamInput(String name, Integer sortOrder, Boolean active) {
    }

    @Transactional
    public ServiceSubStream createSubStream(String streamCode, SubStreamInput input, UUID staffUserId) {
        ServiceStream stream = get(streamCode);
        String name = requireName(input.name(), MAX_SUB_STREAM_NAME, "sub-stream");
        subStreamRepository.findByStreamCodeAndNameIgnoreCase(stream.getCode(), name).ifPresent(existing -> {
            throw new InvalidServiceStreamException(stream.getName() + " already has a sub-stream called "
                    + existing.getName() + (existing.isActive() ? "." : " (switched off: switch it back on instead)."));
        });
        int sortOrder = input.sortOrder() != null ? input.sortOrder()
                : subStreamRepository.findByStreamCodeOrderBySortOrderAscNameAsc(stream.getCode()).stream()
                        .mapToInt(ServiceSubStream::getSortOrder).max().orElse(0) + 1;
        ServiceSubStream subStream = new ServiceSubStream(stream.getCode(), name, sortOrder, clock.instant());
        subStreamRepository.save(subStream);
        auditLogService.append(staffUserId, null, "SERVICE_SUB_STREAM_CREATED", "ServiceSubStream",
                subStream.getId().toString(), null, AuditDetails.of("stream", stream.getCode(), "name", name));
        return subStream;
    }

    @Transactional
    public ServiceSubStream updateSubStream(String streamCode, UUID id, SubStreamInput input, UUID staffUserId) {
        ServiceSubStream subStream = subStreamRepository.findById(id)
                .filter(s -> s.getStreamCode().equals(streamCode))
                .orElseThrow(() -> new InvalidServiceStreamException("That sub-stream doesn't exist."));
        String before = AuditDetails.of("name", subStream.getName(), "active", subStream.isActive());
        String name = requireName(input.name(), MAX_SUB_STREAM_NAME, "sub-stream");
        subStreamRepository.findByStreamCodeAndNameIgnoreCase(streamCode, name)
                .filter(other -> !other.getId().equals(id))
                .ifPresent(other -> {
                    throw new InvalidServiceStreamException("This stream already has a sub-stream called "
                            + other.getName() + ".");
                });
        subStream.update(name, input.sortOrder() == null ? subStream.getSortOrder() : input.sortOrder(),
                input.active() == null ? subStream.isActive() : input.active(), clock.instant());
        subStreamRepository.save(subStream);
        auditLogService.append(staffUserId, null, "SERVICE_SUB_STREAM_UPDATED", "ServiceSubStream", id.toString(),
                before, AuditDetails.of("name", subStream.getName(), "active", subStream.isActive()));
        return subStream;
    }

    // ---- helpers -----------------------------------------------------------

    private void requireLetterFree(String letter, String exceptCode) {
        streamRepository.findFirstByActiveTrueAndTicketLetter(letter)
                .filter(other -> !other.getCode().equals(exceptCode))
                .ifPresent(other -> {
                    throw new InvalidServiceStreamException(other.getName() + " already prints the letter " + letter
                            + " on its tickets. Choose another letter.");
                });
    }

    private static String nameTakenMessage(ServiceStream existing) {
        return "There is already a stream called " + existing.getName()
                + (existing.isActive() ? "." : " (switched off: switch it back on instead).");
    }

    private static String requireName(String raw, int max, String what) {
        String name = raw == null ? "" : raw.trim().replaceAll("\\s+", " ");
        if (name.isEmpty()) {
            throw new InvalidServiceStreamException("Enter the " + what + "'s name.");
        }
        if (name.length() > max) {
            throw new InvalidServiceStreamException("A " + what + " name can be at most " + max + " characters.");
        }
        return name;
    }

    static String normalizeLetter(String raw) {
        String letter = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
        if (!letter.matches("[A-Z]")) {
            throw new InvalidServiceStreamException("The ticket letter must be one letter, A to Z.");
        }
        if (letter.equals("P")) {
            throw new InvalidServiceStreamException("P is the pharmacy's ticket letter. Choose another letter.");
        }
        return letter;
    }

    static String normalizeColour(String raw) {
        String colour = raw == null ? "" : raw.trim();
        if (!colour.matches("#[0-9A-Fa-f]{6}")) {
            throw new InvalidServiceStreamException("Choose a colour like #2563EB.");
        }
        return colour.toUpperCase(Locale.ROOT);
    }

    private static String trimToNull(String raw, int max) {
        if (!StringUtils.hasText(raw)) {
            return null;
        }
        String value = raw.trim();
        if (value.length() > max) {
            throw new InvalidServiceStreamException("The description can be at most " + max + " characters.");
        }
        return value;
    }

    // The fixed key a new stream is stored under, made from its name
    // ("Mental Health Services" -> MENTAL_HEALTH_SERVICES), kept unique.
    private String newCode(String name) {
        String base = name.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]+", "_").replaceAll("^_+|_+$", "");
        if (base.isEmpty() || !Character.isLetter(base.charAt(0))) {
            base = "STREAM_" + base;
        }
        if (base.equals("REGISTRATION") || base.equals("PHARMACY")) {
            base = base + "_STREAM";
        }
        base = base.length() > 26 ? base.substring(0, 26).replaceAll("_+$", "") : base;
        String code = base;
        for (int n = 2; streamRepository.existsById(code); n++) {
            code = base + "_" + n;
        }
        return code;
    }

    private static String describe(ServiceStream s) {
        return AuditDetails.of("name", s.getName(), "ticketLetter", s.getTicketLetter(), "colour", s.getColour(),
                "active", s.isActive());
    }
}
