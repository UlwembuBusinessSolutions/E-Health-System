package co.ehealth.platform.facility;

import co.ehealth.platform.core.audit.AuditDetails;
import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.identity.User;
import co.ehealth.platform.identity.UserRepository;
import co.ehealth.platform.identity.UserStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class FacilityAccessOverrideService {
    private static final int MIN_DURATION_MINUTES = 15;
    private static final int MAX_DURATION_MINUTES = 8 * 60;
    private static final int MIN_REASON_LENGTH = 10;

    private final FacilityAccessOverrideRepository overrides;
    private final FacilityRepository facilities;
    private final UserRepository users;
    private final FacilityAccess facilityAccess;
    private final AuditLogService auditLog;
    private final Clock clock;

    public FacilityAccessOverrideService(FacilityAccessOverrideRepository overrides, FacilityRepository facilities,
            UserRepository users, FacilityAccess facilityAccess, AuditLogService auditLog, Clock clock) {
        this.overrides = overrides;
        this.facilities = facilities;
        this.users = users;
        this.facilityAccess = facilityAccess;
        this.auditLog = auditLog;
        this.clock = clock;
    }

    @Transactional
    public FacilityAccessOverride grant(UUID targetUserId, UUID facilityId, UUID grantedBy,
                                        String reason, int durationMinutes) {
        String statedReason = reason == null ? "" : reason.trim();
        if (statedReason.length() < MIN_REASON_LENGTH || statedReason.length() > 500) {
            throw new IllegalArgumentException("Enter a reason of 10 to 500 characters.");
        }
        if (durationMinutes < MIN_DURATION_MINUTES || durationMinutes > MAX_DURATION_MINUTES) {
            throw new IllegalArgumentException("Temporary access must last between 15 minutes and 8 hours.");
        }
        User target = users.findById(targetUserId)
                .orElseThrow(() -> new IllegalArgumentException("Staff member was not found."));
        if (target.getStatus() != UserStatus.ACTIVE) {
            throw new IllegalArgumentException("Temporary access can only be granted to active staff.");
        }
        Facility facility = facilities.findById(facilityId)
                .orElseThrow(FacilityNotFoundException::new);
        if (!facility.isActive()) throw new IllegalArgumentException("The target facility is inactive.");
        if (facilityAccess.isAssigned(targetUserId, facilityId)) {
            throw new IllegalArgumentException("This staff member is already assigned to that facility.");
        }

        Instant now = clock.instant();
        Instant expiresAt = now.plus(Duration.ofMinutes(durationMinutes));
        FacilityAccessOverride saved = overrides.save(new FacilityAccessOverride(targetUserId, facilityId,
                grantedBy, statedReason, now, expiresAt));
        auditLog.append(grantedBy, facilityId, "FACILITY_TEMP_ACCESS_GRANTED", "FacilityAccessOverride",
                saved.getId().toString(), null,
                AuditDetails.of("staffUserId", targetUserId, "facilityId", facilityId,
                        "reason", statedReason, "expiresAt", expiresAt.toString(),
                        "durationMinutes", durationMinutes));
        return saved;
    }

    @Transactional(readOnly = true)
    public List<FacilityAccessOverride> activeFor(UUID targetUserId) {
        return overrides.findByUserIdAndRevokedAtIsNullAndExpiresAtAfterOrderByExpiresAtAsc(
                targetUserId, clock.instant());
    }

    @Transactional
    public void revoke(UUID targetUserId, UUID overrideId, UUID revokedBy) {
        FacilityAccessOverride override = overrides.findByIdAndUserIdAndRevokedAtIsNull(overrideId, targetUserId)
                .orElseThrow(() -> new IllegalArgumentException("Active temporary access was not found."));
        Instant now = clock.instant();
        override.revoke(revokedBy, now);
        auditLog.append(revokedBy, override.getFacilityId(), "FACILITY_TEMP_ACCESS_REVOKED",
                "FacilityAccessOverride", override.getId().toString(),
                AuditDetails.of("reason", override.getReason(), "expiresAt", override.getExpiresAt().toString()),
                AuditDetails.of("revokedAt", now.toString(), "staffUserId", targetUserId));
    }

    public boolean isActive(UUID targetUserId, UUID facilityId) {
        return overrides.existsByUserIdAndFacilityIdAndRevokedAtIsNullAndExpiresAtAfter(
                targetUserId, facilityId, clock.instant());
    }
}
