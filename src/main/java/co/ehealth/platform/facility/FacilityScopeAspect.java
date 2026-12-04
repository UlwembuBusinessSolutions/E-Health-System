package co.ehealth.platform.facility;

import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.core.security.AuthenticatedPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.annotation.RequestParam;

import java.lang.reflect.Array;
import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Enforces facility scope at the API boundary for query and request-body facility selectors. */
@Aspect
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class FacilityScopeAspect {

    private final FacilityAccess facilityAccess;
    private final AuditLogService auditLogService;
    private final HttpServletRequest request;

    public FacilityScopeAspect(FacilityAccess facilityAccess, AuditLogService auditLogService,
                               HttpServletRequest request) {
        this.facilityAccess = facilityAccess;
        this.auditLogService = auditLogService;
        this.request = request;
    }

    @Around("execution(public * co.ehealth.platform..*Controller.*(..))")
    public Object enforceFacilityScope(ProceedingJoinPoint point) throws Throwable {
        Object principal = SecurityContextHolder.getContext().getAuthentication() == null ? null
                : SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        if (!(principal instanceof AuthenticatedPrincipal staff)) return point.proceed();

        Method method = ((MethodSignature) point.getSignature()).getMethod();
        Parameter[] parameters = method.getParameters();
        Object[] arguments = point.getArgs();
        for (int index = 0; index < parameters.length; index++) {
            Parameter parameter = parameters[index];
            Object argument = arguments[index];
            if (argument == null) continue;
            if (isFacilityParameter(parameter)) {
                checkValue(staff.userId(), argument, method);
            } else if (parameter.isAnnotationPresent(org.springframework.web.bind.annotation.RequestBody.class)) {
                checkBody(staff.userId(), argument, method);
            }
        }
        Object result = point.proceed();
        checkResponse(staff.userId(), result, Collections.newSetFromMap(new IdentityHashMap<>()));
        return result;
    }

    private boolean isFacilityParameter(Parameter parameter) {
        if (parameter.getName().equals("facilityId") || parameter.getName().equals("facilityIds")) return true;
        RequestParam annotation = parameter.getAnnotation(RequestParam.class);
        return annotation != null && (annotation.name().equals("facilityId") || annotation.value().equals("facilityId"));
    }

    private void checkBody(UUID userId, Object body, Method method) {
        if (body instanceof Map<?, ?> map) {
            checkValue(userId, map.get("facilityId"), method);
            checkValue(userId, map.get("facilityIds"), method);
            checkValue(userId, map.get("additionalFacilityIds"), method);
            return;
        }
        // API command DTOs are records. Inspect only the facility selectors,
        // avoiding accidental treatment of unrelated UUIDs (patient, staff, etc.) as facilities.
        if (body.getClass().isRecord()) {
            for (var component : body.getClass().getRecordComponents()) {
                if (!component.getName().equals("facilityId") && !component.getName().equals("facilityIds")
                        && !component.getName().equals("additionalFacilityIds")) continue;
                try {
                    checkValue(userId, component.getAccessor().invoke(body), method);
                } catch (ReflectiveOperationException exception) {
                    throw new IllegalStateException("Could not inspect facility scope in request", exception);
                }
            }
        }
    }

    private void checkValue(UUID userId, Object value, Method method) {
        if (value == null) return;
        if (value instanceof UUID facilityId) {
            boolean organizationAdmin = isOrganizationAdmin(userId);
            boolean assigned = organizationAdmin || facilityAccess.isAssigned(userId, facilityId);
            var override = facilityAccess.activeOverride(userId, facilityId);
            if (!assigned && override.isEmpty()) throw new FacilityAccessDeniedException();

            // Geozones are an optional additional restriction. An unconfigured
            // zone must not lock staff out of their assigned clinic. A time-
            // limited, reasoned coverage grant can cross both assignment and
            // geozone boundaries until its expiry or revocation.
            boolean geozoneConfigured = facilityAccess.hasConfiguredGeozone(facilityId);
            boolean withinGeozone = organizationAdmin || !geozoneConfigured || locationWithin(facilityId);
            if (assigned && !withinGeozone) throw new FacilityGeozoneDeniedException();

            if (!assigned && override.isPresent()) {
                @SuppressWarnings("unchecked")
                Set<String> logged = (Set<String>) request.getAttribute("facility.temporary.override.used");
                if (logged == null) {
                    logged = new java.util.HashSet<>();
                    request.setAttribute("facility.temporary.override.used", logged);
                }
                var grant = override.get();
                if (logged.add(grant.id().toString())) {
                    auditLogService.append(userId, facilityId, "FACILITY_TEMP_ACCESS_USED", "FacilityAccessOverride",
                            grant.id().toString(), null,
                            co.ehealth.platform.core.audit.AuditDetails.of("reason", grant.reason(),
                                    "expiresAt", grant.expiresAt().toString(), "route",
                                    request.getMethod() + " " + request.getRequestURI()));
                }
            }
            return;
        }
        if (value instanceof Collection<?> values) {
            for (Object item : values) checkValue(userId, item, method);
        } else if (value.getClass().isArray()) {
            for (int i = 0; i < Array.getLength(value); i++) checkValue(userId, Array.get(value, i), method);
        }
    }

    private boolean isOrganizationAdmin(UUID userId) {
        Boolean cached = (Boolean) request.getAttribute("facility.organization.admin");
        if (cached == null) {
            cached = facilityAccess.isOrganizationAdmin(userId);
            request.setAttribute("facility.organization.admin", cached);
        }
        return cached;
    }

    private Location requestLocation() {
        try {
            String latitude = request.getHeader("X-Geofence-Latitude");
            String longitude = request.getHeader("X-Geofence-Longitude");
            String accuracy = request.getHeader("X-Geofence-Accuracy");
            if (latitude == null || longitude == null || accuracy == null) return null;
            return new Location(Double.parseDouble(latitude), Double.parseDouble(longitude),
                    Double.parseDouble(accuracy));
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private boolean locationWithin(UUID facilityId) {
        Location location = requestLocation();
        return location != null && geozoneResults().computeIfAbsent(facilityId, ignored ->
                facilityAccess.isWithinGeozone(facilityId, location.latitude(), location.longitude(),
                        location.accuracyMeters()));
    }

    @SuppressWarnings("unchecked")
    private Map<UUID, Boolean> geozoneResults() {
        Map<UUID, Boolean> results = (Map<UUID, Boolean>) request.getAttribute("facility.geozone.results");
        if (results == null) {
            results = new java.util.HashMap<>();
            request.setAttribute("facility.geozone.results", results);
        }
        return results;
    }

    private record Location(double latitude, double longitude, double accuracyMeters) { }

    private void checkResponse(UUID userId, Object value, Set<Object> seen) {
        if (value == null || isScalar(value.getClass()) || !seen.add(value)) return;
        if (value instanceof org.springframework.http.ResponseEntity<?> response) {
            checkResponse(userId, response.getBody(), seen);
        } else if (value instanceof Map<?, ?> map) {
            for (var entry : map.entrySet()) {
                if ("facilityId".equals(entry.getKey())) checkValue(userId, entry.getValue(), null);
                else if (entry.getValue() != null) checkResponse(userId, entry.getValue(), seen);
            }
        } else if (value instanceof Iterable<?> iterable) {
            Iterator<?> iterator = iterable.iterator();
            while (iterator.hasNext()) checkResponse(userId, iterator.next(), seen);
        } else if (value.getClass().isArray()) {
            for (int i = 0; i < Array.getLength(value); i++) checkResponse(userId, Array.get(value, i), seen);
        } else if (value.getClass().isRecord()) {
            for (var component : value.getClass().getRecordComponents()) {
                try {
                    Object componentValue = component.getAccessor().invoke(value);
                    if (component.getName().equals("facilityId")) checkValue(userId, componentValue, null);
                    else if (component.getName().equals("visitId") && componentValue instanceof UUID visitId) {
                        checkValue(userId, facilityAccess.requireVisit(userId, visitId), null);
                    }
                    else checkResponse(userId, componentValue, seen);
                } catch (ReflectiveOperationException exception) {
                    throw new IllegalStateException("Could not inspect facility scope in response", exception);
                }
            }
        }
    }

    private boolean isScalar(Class<?> type) {
        return type.isPrimitive() || type.isEnum() || type == String.class || Number.class.isAssignableFrom(type)
                || type == Boolean.class || type == Character.class || type == UUID.class
                || java.time.temporal.Temporal.class.isAssignableFrom(type);
    }
}
