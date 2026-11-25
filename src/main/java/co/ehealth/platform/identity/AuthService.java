// package co.ehealth.platform.identity;

// import co.ehealth.platform.core.audit.AuditLogService;
// import co.ehealth.platform.core.security.DummyHash;
// import co.ehealth.platform.core.security.InvalidTokenException;
// import co.ehealth.platform.core.security.JwtService;
// import co.ehealth.platform.core.security.SessionActivityStore;
// import co.ehealth.platform.core.tenant.TenantContext;
// import com.fasterxml.jackson.core.JsonProcessingException;
// import com.fasterxml.jackson.databind.ObjectMapper;
// import org.springframework.beans.factory.annotation.Value;
// import org.springframework.security.crypto.password.PasswordEncoder;
// import org.springframework.stereotype.Service;
// import org.springframework.transaction.annotation.Transactional;

// import co.ehealth.platform.identity.mfa.MfaChallenge;
// import co.ehealth.platform.identity.mfa.MfaService;

// import java.time.Clock;
// import java.time.Duration;
// import java.time.Instant;
// import java.util.List;
// import java.util.Optional;
// import java.util.UUID;

// @Service
// public class AuthService {

//     private static final int MAX_FAILED_ATTEMPTS = 5;
//     private static final Duration FAILURE_WINDOW = Duration.ofHours(1);
//     private static final Duration LOCKOUT_DURATION = Duration.ofMinutes(30);

//     private final UserRepository userRepository;
//     private final PasswordEncoder passwordEncoder;
//     private final JwtService jwtService;
//     private final AuditLogService auditLogService;
//     private final SessionActivityStore activityStore;
//     private final Clock clock;
//     private final ObjectMapper objectMapper;
//     private final Duration idleTimeout;

//     private final MfaService mfaService;

//     public AuthService(UserRepository userRepository, PasswordEncoder passwordEncoder, JwtService jwtService,
//             AuditLogService auditLogService, SessionActivityStore activityStore, Clock clock,
//             ObjectMapper objectMapper, MfaService mfaService,
//             @Value("${app.idle-lock.timeout-minutes}") long idleTimeoutMinutes) {
//         this.userRepository = userRepository;
//         this.passwordEncoder = passwordEncoder;
//         this.jwtService = jwtService;
//         this.auditLogService = auditLogService;
//         this.activityStore = activityStore;
//         this.clock = clock;
//         this.objectMapper = objectMapper;
//         this.idleTimeout = Duration.ofMinutes(idleTimeoutMinutes);
//         this.mfaService = mfaService;
//     }

//     // noRollbackFor is load-bearing, not defensive polish: this method
//     // records a failed attempt on the User entity (registerFailedAttempt())
//     // and then throws InvalidCredentialsException/AccountLockedException to
//     // signal the failure to the caller. Both are unchecked, and Spring's
//     // default @Transactional behavior rolls back the whole transaction on
//     // any unchecked exception — which would silently discard the very
//     // bookkeeping this method just did, every single time, since the
//     // exception that reports "login failed" is thrown from inside the same
//     // transaction that recorded why. Without this, failedLoginCount never
//     // advances past 0 and the lockout policy never engages.
//     @Transactional(noRollbackFor = { InvalidCredentialsException.class, AccountLockedException.class })
//     public JwtService.IssuedToken login(String email, String rawPassword) {
//         Instant now = clock.instant();
//         Optional<User> maybeUser = userRepository.findByEmail(email);
//         maybeUser.ifPresent(user -> autoUnlockIfExpired(user, now));

//         if (maybeUser.isPresent() && maybeUser.get().getStatus() == UserStatus.LOCKED) {
//             // Still within LOCKOUT_DURATION — reject before touching BCrypt
//             // at all. Running the password check here would let repeated
//             // retries during the window keep extending the lockout, since
//             // registerFailedAttempt below stamps a fresh lastFailedLoginAt
//             // on every call.
//             throw new AccountLockedException(remainingLockoutSeconds(maybeUser.get(), now));
//         }

//         String hashToCheck = maybeUser.map(User::getPasswordHash).orElse(DummyHash.VALUE);
//         boolean passwordMatches = passwordEncoder.matches(rawPassword, hashToCheck);

//         if (maybeUser.isEmpty() || !passwordMatches || maybeUser.get().getStatus() != UserStatus.ACTIVE) {
//             // DISABLED is deliberately excluded from the counter: it's an
//             // admin action, not something failed attempts should ever be
//             // able to escalate past.
//             maybeUser.filter(user -> user.getStatus() != UserStatus.DISABLED)
//                     .ifPresent(user -> registerFailedAttempt(user, now));
//             throw new InvalidCredentialsException();
//         }

//         User user = maybeUser.get();
//         // Captured before either field changes below — lastLoginAt shows
//         // login history continuity (when this person was last here, not
//         // just that they're here now), and a nonzero failedLoginCount going
//         // to zero is itself a meaningful signal (this login followed one or
//         // more failed attempts, within FAILURE_WINDOW). Every other
//         // auditLogService.append() call site in this codebase still passes
//         // null for both — LOGIN is the first action where the state that
//         // actually changes is worth recording rather than just the fact
//         // that the action happened. ipAddress/device are no longer passed
//         // explicitly — append() derives both itself from the current
//         // request via RequestMetadata.
//         String beforeValue = serializeLoginState(user.getFailedLoginCount(), user.getLastLoginAt());

//         user.resetFailedAttempts();
//         user.setLastLoginAt(now);

//         List<String> roles = userRepository.findRoleNames(user.getId());
//         JwtService.IssuedToken issued = jwtService.issue(
//                 user.getId(), TenantContext.getCurrentTenant(), roles, user.getTokenVersion());

//         activityStore.registerSession(issued.jti(), now, issued.expiresAt(), now);
//         activityStore.recordActivity(issued.jti(), now);
//         String afterValue = serializeLoginState(user.getFailedLoginCount(), user.getLastLoginAt());
//         auditLogService.append(user.getId(), null, "LOGIN", "User", user.getId().toString(),
//                 beforeValue, afterValue);

//         return issued;
//     }

//     // AuditLog.beforeValue/afterValue are a raw JSON column (jsonb) — the
//     // caller supplies already-serialized text, nothing downstream converts
//     // a POJO for it. Swallows serialization failure the same way
//     // EmailService swallows a failed send: a malformed audit detail
//     // shouldn't be able to fail a successful login, and a two-field record
//     // has no real way to fail here anyway.
//     private String serializeLoginState(int failedLoginCount, Instant lastLoginAt) {
//         try {
//             return objectMapper.writeValueAsString(new LoginStateSnapshot(failedLoginCount, lastLoginAt));
//         } catch (JsonProcessingException e) {
//             return null;
//         }
//     }

//     private record LoginStateSnapshot(int failedLoginCount, Instant lastLoginAt) {
//     }

//     // MicrosoftSsoService's own why-note: by the time this runs, Microsoft
//     // has already verified the person's identity (the code exchange
//     // succeeded using this org's real client secret, and email came back
//     // from a live Graph API call) — there's no password to check and
//     // therefore no failed-attempt/lockout bookkeeping the way login()
//     // above has. Still refuses a non-ACTIVE account (LOCKED or DISABLED):
//     // an admin's decision to lock or disable someone shouldn't have a
//     // side door. Returns empty rather than throwing — the caller is a
//     // full-page redirect with nobody to hand a JSON error body to, so
//     // "no session" is a value this method can return, not an exception
//     // that method has to translate.
//     @Transactional
//     public Optional<JwtService.IssuedToken> loginViaSso(String email) {
//         Optional<User> maybeUser = userRepository.findByEmail(email);
//         if (maybeUser.isEmpty() || maybeUser.get().getStatus() != UserStatus.ACTIVE) {
//             return Optional.empty();
//         }

//         User user = maybeUser.get();
//         Instant now = clock.instant();
//         String beforeValue = serializeLoginState(user.getFailedLoginCount(), user.getLastLoginAt());
//         user.setLastLoginAt(now);

//         List<String> roles = userRepository.findRoleNames(user.getId());
//         JwtService.IssuedToken issued = jwtService.issue(
//                 user.getId(), TenantContext.getCurrentTenant(), roles, user.getTokenVersion());

//         activityStore.registerSession(issued.jti(), now, issued.expiresAt(), now);
//         activityStore.recordActivity(issued.jti(), now);
//         String afterValue = serializeLoginState(user.getFailedLoginCount(), user.getLastLoginAt());
//         auditLogService.append(user.getId(), null, "SSO_LOGIN", "User", user.getId().toString(),
//                 beforeValue, afterValue);

//         return Optional.of(issued);
//     }

//     public void logout(String jti, Instant expiresAt) {
//         activityStore.revoke(jti, expiresAt);
//     }

//     public SessionStatus session(String jti, Instant expiresAt) {
//         Instant now = clock.instant();
//         Instant lastActivity = activityStore.getLastActivity(jti);
//         if (expiresAt == null || !expiresAt.isAfter(now) || lastActivity == null || activityStore.isRevoked(jti)) {
//             throw new InvalidTokenException("Session expired", null);
//         }
//         return new SessionStatus(now, expiresAt, lastActivity.plus(idleTimeout), idleTimeout.toSeconds(),
//                 Math.min(60, Math.max(1, idleTimeout.toSeconds() / 2)));
//     }

//     @Transactional(readOnly = true)
//     public ContinuedSession continueSession(UUID userId, String jti, Instant expiresAt, int tokenVersion) {
//         session(jti, expiresAt);
//         User user = userRepository.findById(userId)
//                 .orElseThrow(() -> new InvalidTokenException("Session expired", null));
//         if (user.getStatus() != UserStatus.ACTIVE || user.getTokenVersion() != tokenVersion) {
//             throw new InvalidTokenException("Session expired", null);
//         }
//         List<String> roles = userRepository.findRoleNames(userId);
//         JwtService.IssuedToken issued = jwtService.renew(userId, TenantContext.getCurrentTenant(), roles,
//                 user.getTokenVersion(), jti);
//         Instant now = clock.instant();
//         activityStore.registerSession(jti, now, issued.expiresAt(), now);
//         activityStore.recordActivity(jti, now);
//         SessionStatus status = session(jti, issued.expiresAt());
//         return new ContinuedSession(issued.token(), status.serverTime(), status.expiresAt(), status.idleExpiresAt(),
//                 status.idleTimeoutSeconds(), status.warningSeconds());
//     }

//     public record SessionStatus(Instant serverTime, Instant expiresAt, Instant idleExpiresAt,
//             long idleTimeoutSeconds, long warningSeconds) {
//     }

//     public record ContinuedSession(String accessToken, Instant serverTime, Instant expiresAt, Instant idleExpiresAt,
//             long idleTimeoutSeconds, long warningSeconds) {
//     }

//     @Transactional
//     public void unlock(UUID userId, String jti, String rawPassword) {
//         User user = userRepository.findById(userId).orElseThrow(InvalidCredentialsException::new);
//         if (!passwordEncoder.matches(rawPassword, user.getPasswordHash())) {
//             throw new InvalidCredentialsException();
//         }
//         activityStore.recordActivity(jti, clock.instant());
//     }

//     private void autoUnlockIfExpired(User user, Instant now) {
//         if (user.getStatus() == UserStatus.LOCKED
//                 && Duration.between(user.getLockedAt(), now).compareTo(LOCKOUT_DURATION) >= 0) {
//             user.unlock();
//         }
//     }

//     private long remainingLockoutSeconds(User user, Instant now) {
//         Duration elapsed = Duration.between(user.getLockedAt(), now);
//         return Math.max(0, LOCKOUT_DURATION.minus(elapsed).toSeconds());
//     }

//     // Failures roll off after FAILURE_WINDOW rather than accumulating
//     // forever — a failed attempt from three days ago shouldn't count
//     // toward locking the account today. Crossing MAX_FAILED_ATTEMPTS
//     // within the window locks for LOCKOUT_DURATION; a successful login
//     // above is the other path back to zero.
//     private void registerFailedAttempt(User user, Instant now) {
//         boolean withinWindow = user.getLastFailedLoginAt() != null
//                 && Duration.between(user.getLastFailedLoginAt(), now).compareTo(FAILURE_WINDOW) <= 0;
//         if (!withinWindow) {
//             user.resetFailedAttempts();
//         }
//         user.incrementFailedAttempts();
//         user.setLastFailedLoginAt(now);
//         if (user.getFailedLoginCount() >= MAX_FAILED_ATTEMPTS) {
//             user.lock(now);
//         }
//     }

//     public record LoginResult(JwtService.IssuedToken token, MfaService.ChallengeIssued challenge) {
//         static LoginResult session(JwtService.IssuedToken t) {
//             return new LoginResult(t, null);
//         }

//         static LoginResult challenged(MfaService.ChallengeIssued c) {
//             return new LoginResult(null, c);
//         }
//     }

//     @Transactional(noRollbackFor = { InvalidCredentialsException.class, AccountLockedException.class })
//     public LoginResult login(String email, String rawPassword) {
//         // ... unchanged: lookup, auto-unlock, LOCKED check, password check, failure
//         // branch ...

//         User user = maybeUser.get();
//         MfaService.Requirement requirement = mfaService.requirementFor(user.getId());
//         if (requirement != MfaService.Requirement.NONE) {
//             auditLogService.append(user.getId(), null, "LOGIN_MFA_CHALLENGED", "User",
//                     user.getId().toString(), null, null);
//             return LoginResult.challenged(mfaService.createChallenge(user.getId(),
//                     requirement == MfaService.Requirement.ENROL
//                             ? MfaChallenge.Purpose.ENROL
//                             : MfaChallenge.Purpose.VERIFY));
//         }
//         return LoginResult.session(issueSession(user, now, "LOGIN"));
//     }

//     // Called by MfaFlowService once the second factor has been proven.
//     @Transactional
//     public JwtService.IssuedToken completeMfaLogin(UUID userId) {
//         User user = userRepository.findById(userId).orElseThrow(InvalidCredentialsException::new);
//         return issueSession(user, clock.instant(), "LOGIN");
//     }

//     // Exactly the old success path, moved verbatim.
//     private JwtService.IssuedToken issueSession(User user, Instant now, String auditAction) {
//         String beforeValue = serializeLoginState(user.getFailedLoginCount(), user.getLastLoginAt());
//         user.resetFailedAttempts();
//         user.setLastLoginAt(now);
//         List<String> roles = userRepository.findRoleNames(user.getId());
//         JwtService.IssuedToken issued = jwtService.issue(
//                 user.getId(), TenantContext.getCurrentTenant(), roles, user.getTokenVersion());
//         activityStore.registerSession(issued.jti(), now, issued.expiresAt(), now);
//         activityStore.recordActivity(issued.jti(), now);
//         String afterValue = serializeLoginState(user.getFailedLoginCount(), user.getLastLoginAt());
//         auditLogService.append(user.getId(), null, auditAction, "User", user.getId().toString(),
//                 beforeValue, afterValue);
//         return issued;
//     }
// }

package co.ehealth.platform.identity;

import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.core.security.DummyHash;
import co.ehealth.platform.core.security.InvalidTokenException;
import co.ehealth.platform.core.security.JwtService;
import co.ehealth.platform.core.security.SessionActivityStore;
import co.ehealth.platform.core.tenant.TenantContext;
import co.ehealth.platform.identity.mfa.MfaChallenge;
import co.ehealth.platform.identity.mfa.MfaService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class AuthService {

    private static final int MAX_FAILED_ATTEMPTS = 5;
    private static final Duration FAILURE_WINDOW = Duration.ofHours(1);
    private static final Duration LOCKOUT_DURATION = Duration.ofMinutes(30);

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final AuditLogService auditLogService;
    private final SessionActivityStore activityStore;
    private final Clock clock;
    private final ObjectMapper objectMapper;
    private final Duration idleTimeout;
    private final MfaService mfaService;

    public AuthService(UserRepository userRepository, PasswordEncoder passwordEncoder, JwtService jwtService,
            AuditLogService auditLogService, SessionActivityStore activityStore, Clock clock,
            ObjectMapper objectMapper, MfaService mfaService,
            @Value("${app.idle-lock.timeout-minutes}") long idleTimeoutMinutes) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.auditLogService = auditLogService;
        this.activityStore = activityStore;
        this.clock = clock;
        this.objectMapper = objectMapper;
        this.idleTimeout = Duration.ofMinutes(idleTimeoutMinutes);
        this.mfaService = mfaService;
    }

    // Either a finished session (token) or, when MFA applies, a challenge the
    // client must complete via /api/v1/auth/mfa/** before any token exists.
    public record LoginResult(JwtService.IssuedToken token, MfaService.ChallengeIssued challenge) {
        static LoginResult session(JwtService.IssuedToken t) {
            return new LoginResult(t, null);
        }

        static LoginResult challenged(MfaService.ChallengeIssued c) {
            return new LoginResult(null, c);
        }
    }

    // noRollbackFor is load-bearing, not defensive polish: this method
    // records a failed attempt on the User entity (registerFailedAttempt())
    // and then throws InvalidCredentialsException/AccountLockedException to
    // signal the failure to the caller. Both are unchecked, and Spring's
    // default @Transactional behavior rolls back the whole transaction on
    // any unchecked exception — which would silently discard the very
    // bookkeeping this method just did, every single time, since the
    // exception that reports "login failed" is thrown from inside the same
    // transaction that recorded why. Without this, failedLoginCount never
    // advances past 0 and the lockout policy never engages.
    @Transactional(noRollbackFor = { InvalidCredentialsException.class, AccountLockedException.class })
    public LoginResult login(String email, String rawPassword) {
        Instant now = clock.instant();
        Optional<User> maybeUser = userRepository.findByEmail(email);
        maybeUser.ifPresent(user -> autoUnlockIfExpired(user, now));

        if (maybeUser.isPresent() && maybeUser.get().getStatus() == UserStatus.LOCKED) {
            // Still within LOCKOUT_DURATION — reject before touching BCrypt
            // at all. Running the password check here would let repeated
            // retries during the window keep extending the lockout, since
            // registerFailedAttempt below stamps a fresh lastFailedLoginAt
            // on every call.
            throw new AccountLockedException(remainingLockoutSeconds(maybeUser.get(), now));
        }

        String hashToCheck = maybeUser.map(User::getPasswordHash).orElse(DummyHash.VALUE);
        boolean passwordMatches = passwordEncoder.matches(rawPassword, hashToCheck);

        if (maybeUser.isEmpty() || !passwordMatches || maybeUser.get().getStatus() != UserStatus.ACTIVE) {
            // DISABLED is deliberately excluded from the counter: it's an
            // admin action, not something failed attempts should ever be
            // able to escalate past.
            maybeUser.filter(user -> user.getStatus() != UserStatus.DISABLED)
                    .ifPresent(user -> registerFailedAttempt(user, now));
            throw new InvalidCredentialsException();
        }

        User user = maybeUser.get();

        // Password is correct. If MFA applies to this person, stop here and
        // hand back a challenge instead of a session: no JWT is issued, no
        // lastLoginAt/failedLoginCount change, until the second factor is
        // proven (MfaFlowService -> completeMfaLogin below). With no policy
        // and no enrolment this is NONE and login behaves exactly as before.
        MfaService.Requirement requirement = mfaService.requirementFor(user.getId());
        if (requirement != MfaService.Requirement.NONE) {
            auditLogService.append(user.getId(), null, "LOGIN_MFA_CHALLENGED", "User",
                    user.getId().toString(), null, null);
            return LoginResult.challenged(mfaService.createChallenge(user.getId(),
                    requirement == MfaService.Requirement.ENROL
                            ? MfaChallenge.Purpose.ENROL
                            : MfaChallenge.Purpose.VERIFY));
        }
        return LoginResult.session(issueSession(user, now, "LOGIN"));
    }

    // Called by MfaFlowService once the second factor has been proven.
    @Transactional
    public JwtService.IssuedToken completeMfaLogin(UUID userId) {
        User user = userRepository.findById(userId).orElseThrow(InvalidCredentialsException::new);
        return issueSession(user, clock.instant(), "LOGIN");
    }

    // The original login success path, moved here verbatim so password-only
    // login and post-MFA login produce identical sessions and audit rows.
    //
    // Captured before either field changes — lastLoginAt shows login history
    // continuity (when this person was last here, not just that they're here
    // now), and a nonzero failedLoginCount going to zero is itself a
    // meaningful signal (this login followed one or more failed attempts,
    // within FAILURE_WINDOW). ipAddress/device are derived by append() itself
    // from the current request via RequestMetadata.
    private JwtService.IssuedToken issueSession(User user, Instant now, String auditAction) {
        String beforeValue = serializeLoginState(user.getFailedLoginCount(), user.getLastLoginAt());

        user.resetFailedAttempts();
        user.setLastLoginAt(now);

        List<String> roles = userRepository.findRoleNames(user.getId());
        JwtService.IssuedToken issued = jwtService.issue(
                user.getId(), TenantContext.getCurrentTenant(), roles, user.getTokenVersion());

        activityStore.registerSession(issued.jti(), now, issued.expiresAt(), now);
        activityStore.recordActivity(issued.jti(), now);
        String afterValue = serializeLoginState(user.getFailedLoginCount(), user.getLastLoginAt());
        auditLogService.append(user.getId(), null, auditAction, "User", user.getId().toString(),
                beforeValue, afterValue);

        return issued;
    }

    // AuditLog.beforeValue/afterValue are a raw JSON column (jsonb) — the
    // caller supplies already-serialized text, nothing downstream converts
    // a POJO for it. Swallows serialization failure the same way
    // EmailService swallows a failed send: a malformed audit detail
    // shouldn't be able to fail a successful login, and a two-field record
    // has no real way to fail here anyway.
    private String serializeLoginState(int failedLoginCount, Instant lastLoginAt) {
        try {
            return objectMapper.writeValueAsString(new LoginStateSnapshot(failedLoginCount, lastLoginAt));
        } catch (JsonProcessingException e) {
            return null;
        }
    }

    private record LoginStateSnapshot(int failedLoginCount, Instant lastLoginAt) {
    }

    // MicrosoftSsoService's own why-note: by the time this runs, Microsoft
    // has already verified the person's identity (the code exchange
    // succeeded using this org's real client secret, and email came back
    // from a live Graph API call) — there's no password to check and
    // therefore no failed-attempt/lockout bookkeeping the way login()
    // above has. Still refuses a non-ACTIVE account (LOCKED or DISABLED):
    // an admin's decision to lock or disable someone shouldn't have a
    // side door. Returns empty rather than throwing — the caller is a
    // full-page redirect with nobody to hand a JSON error body to, so
    // "no session" is a value this method can return, not an exception
    // that method has to translate.
    @Transactional
    public Optional<JwtService.IssuedToken> loginViaSso(String email) {
        Optional<User> maybeUser = userRepository.findByEmail(email);
        if (maybeUser.isEmpty() || maybeUser.get().getStatus() != UserStatus.ACTIVE) {
            return Optional.empty();
        }

        User user = maybeUser.get();
        Instant now = clock.instant();
        String beforeValue = serializeLoginState(user.getFailedLoginCount(), user.getLastLoginAt());
        user.setLastLoginAt(now);

        List<String> roles = userRepository.findRoleNames(user.getId());
        JwtService.IssuedToken issued = jwtService.issue(
                user.getId(), TenantContext.getCurrentTenant(), roles, user.getTokenVersion());

        activityStore.registerSession(issued.jti(), now, issued.expiresAt(), now);
        activityStore.recordActivity(issued.jti(), now);
        String afterValue = serializeLoginState(user.getFailedLoginCount(), user.getLastLoginAt());
        auditLogService.append(user.getId(), null, "SSO_LOGIN", "User", user.getId().toString(),
                beforeValue, afterValue);

        return Optional.of(issued);
    }

    public void logout(String jti, Instant expiresAt) {
        activityStore.revoke(jti, expiresAt);
    }

    public SessionStatus session(String jti, Instant expiresAt) {
        Instant now = clock.instant();
        Instant lastActivity = activityStore.getLastActivity(jti);
        if (expiresAt == null || !expiresAt.isAfter(now) || lastActivity == null || activityStore.isRevoked(jti)) {
            throw new InvalidTokenException("Session expired", null);
        }
        return new SessionStatus(now, expiresAt, lastActivity.plus(idleTimeout), idleTimeout.toSeconds(),
                Math.min(60, Math.max(1, idleTimeout.toSeconds() / 2)));
    }

    @Transactional(readOnly = true)
    public ContinuedSession continueSession(UUID userId, String jti, Instant expiresAt, int tokenVersion) {
        session(jti, expiresAt);
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new InvalidTokenException("Session expired", null));
        if (user.getStatus() != UserStatus.ACTIVE || user.getTokenVersion() != tokenVersion) {
            throw new InvalidTokenException("Session expired", null);
        }
        List<String> roles = userRepository.findRoleNames(userId);
        JwtService.IssuedToken issued = jwtService.renew(userId, TenantContext.getCurrentTenant(), roles,
                user.getTokenVersion(), jti);
        Instant now = clock.instant();
        activityStore.registerSession(jti, now, issued.expiresAt(), now);
        activityStore.recordActivity(jti, now);
        SessionStatus status = session(jti, issued.expiresAt());
        return new ContinuedSession(issued.token(), status.serverTime(), status.expiresAt(), status.idleExpiresAt(),
                status.idleTimeoutSeconds(), status.warningSeconds());
    }

    public record SessionStatus(Instant serverTime, Instant expiresAt, Instant idleExpiresAt,
            long idleTimeoutSeconds, long warningSeconds) {
    }

    public record ContinuedSession(String accessToken, Instant serverTime, Instant expiresAt, Instant idleExpiresAt,
            long idleTimeoutSeconds, long warningSeconds) {
    }

    // noRollbackFor keeps the audit entry of a wrong password.
    @Transactional(noRollbackFor = InvalidCredentialsException.class)
    public void unlock(UUID userId, String jti, String rawPassword) {
        User user = userRepository.findById(userId).orElseThrow(InvalidCredentialsException::new);
        if (!passwordEncoder.matches(rawPassword, user.getPasswordHash())) {
            auditLogService.append(user.getId(), null, "SESSION_UNLOCK_FAILED", "User", user.getId().toString(),
                    null, null);
            throw new InvalidCredentialsException();
        }
        activityStore.recordActivity(jti, clock.instant());
        auditLogService.append(user.getId(), null, "SESSION_UNLOCKED", "User", user.getId().toString(), null, null);
    }

    private void autoUnlockIfExpired(User user, Instant now) {
        if (user.getStatus() == UserStatus.LOCKED
                && Duration.between(user.getLockedAt(), now).compareTo(LOCKOUT_DURATION) >= 0) {
            user.unlock();
        }
    }

    private long remainingLockoutSeconds(User user, Instant now) {
        Duration elapsed = Duration.between(user.getLockedAt(), now);
        return Math.max(0, LOCKOUT_DURATION.minus(elapsed).toSeconds());
    }

    // Failures roll off after FAILURE_WINDOW rather than accumulating
    // forever — a failed attempt from three days ago shouldn't count
    // toward locking the account today. Crossing MAX_FAILED_ATTEMPTS
    // within the window locks for LOCKOUT_DURATION; a successful login
    // above is the other path back to zero.
    private void registerFailedAttempt(User user, Instant now) {
        boolean withinWindow = user.getLastFailedLoginAt() != null
                && Duration.between(user.getLastFailedLoginAt(), now).compareTo(FAILURE_WINDOW) <= 0;
        if (!withinWindow) {
            user.resetFailedAttempts();
        }
        user.incrementFailedAttempts();
        user.setLastFailedLoginAt(now);
        auditLogService.append(user.getId(), null, "LOGIN_FAILED", "User", user.getId().toString(), null,
                co.ehealth.platform.core.audit.AuditDetails.of("failedAttempts", user.getFailedLoginCount()));
        if (user.getFailedLoginCount() >= MAX_FAILED_ATTEMPTS) {
            user.lock(now);
            auditLogService.append(user.getId(), null, "ACCOUNT_LOCKED", "User", user.getId().toString(), null,
                    co.ehealth.platform.core.audit.AuditDetails.of("reason", "Too many failed sign-ins"));
        }
    }
}