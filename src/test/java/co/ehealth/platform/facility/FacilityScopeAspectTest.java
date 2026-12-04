package co.ehealth.platform.facility;

import co.ehealth.platform.core.audit.AuditLogService;
import co.ehealth.platform.core.security.AuthenticatedPrincipal;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.reflect.MethodSignature;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.RequestParam;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FacilityScopeAspectTest {

    private final UUID staffId = UUID.randomUUID();
    private final UUID facilityId = UUID.randomUUID();
    private final EntityManager entityManager = mock(EntityManager.class);
    private final AuditLogService auditLogService = mock(AuditLogService.class);
    private final MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/patients");
    private final ProceedingJoinPoint point = mock(ProceedingJoinPoint.class);
    private final Query facilitiesQuery = queryReturningList(List.of(facilityId));
    private final Query assignmentQuery = queryReturningSingle(1L);
    private final Query organizationAdminQuery = queryReturningSingle(0L);
    private final Query overrideQuery = queryReturningList(List.of());
    private final Query geozoneConfiguredQuery = queryReturningSingle(1L);
    private final Query zoneQuery = queryReturningSingle(new Object[]{
            BigDecimal.valueOf(-25.7479), BigDecimal.valueOf(28.2293), 500
    });
    private final FacilityScopeAspect aspect;

    FacilityScopeAspectTest() throws Throwable {
        when(entityManager.createNativeQuery(anyString())).thenAnswer(invocation -> {
            String sql = invocation.getArgument(0);
            if (sql.startsWith("SELECT f.id FROM facilities")) return facilitiesQuery;
            if (sql.startsWith("SELECT CASE WHEN EXISTS")) return assignmentQuery;
            if (sql.startsWith("SELECT count(*) FROM user_roles")) return organizationAdminQuery;
            if (sql.startsWith("SELECT id, reason, expires_at FROM facility_access_overrides")) return overrideQuery;
            if (sql.startsWith("SELECT CASE WHEN geofence_latitude")) return geozoneConfiguredQuery;
            if (sql.startsWith("SELECT geofence_latitude")) return zoneQuery;
            throw new AssertionError("Unexpected facility access query: " + sql);
        });
        when(facilitiesQuery.setParameter(eq("u"), any())).thenReturn(facilitiesQuery);
        when(assignmentQuery.setParameter(eq("u"), any())).thenReturn(assignmentQuery);
        when(assignmentQuery.setParameter(eq("f"), any())).thenReturn(assignmentQuery);
        when(organizationAdminQuery.setParameter(eq("u"), any())).thenReturn(organizationAdminQuery);
        when(overrideQuery.setParameter(eq("u"), any())).thenReturn(overrideQuery);
        when(overrideQuery.setParameter(eq("f"), any())).thenReturn(overrideQuery);
        when(geozoneConfiguredQuery.setParameter(eq("facilityId"), any())).thenReturn(geozoneConfiguredQuery);
        when(zoneQuery.setParameter(eq("facilityId"), any())).thenReturn(zoneQuery);

        MethodSignature signature = mock(MethodSignature.class);
        when(signature.getMethod()).thenReturn(TestFacilityController.class
                .getMethod("read", UUID.class));
        when(point.getSignature()).thenReturn(signature);
        when(point.getArgs()).thenReturn(new Object[]{facilityId});
        when(point.proceed()).thenReturn(Map.of("items", List.of()));
        aspect = new FacilityScopeAspect(new FacilityAccess(entityManager), auditLogService, request);
        authenticate();
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void allowsAssignedStaffInsideTheFacilityRadius() throws Throwable {
        setLocation(-25.7485, 28.2293, 20);

        Object result = aspect.enforceFacilityScope(point);

        assertEquals(Map.of("items", List.of()), result);
        verify(point).proceed();
    }

    @Test
    void organizationAdminCanManageAnUnassignedFacilityWithoutBeingInsideItsGpsBoundary() throws Throwable {
        when(organizationAdminQuery.getSingleResult()).thenReturn(1L);
        when(assignmentQuery.getSingleResult()).thenReturn(0L);
        when(geozoneConfiguredQuery.getSingleResult()).thenReturn(1L);

        Object result = aspect.enforceFacilityScope(point);

        assertEquals(Map.of("items", List.of()), result);
        verify(point).proceed();
    }

    @Test
    void allowsAssignedStaffWhenFacilityHasNoOptionalGeozoneConfigured() throws Throwable {
        when(geozoneConfiguredQuery.getSingleResult()).thenReturn(0L);

        Object result = aspect.enforceFacilityScope(point);

        assertEquals(Map.of("items", List.of()), result);
        verify(point).proceed();
    }

    @Test
    void blocksAssignedStaffOutsideTheFacilityRadius() throws Throwable {
        setLocation(-25.7600, 28.2293, 20);

        assertThrows(FacilityGeozoneDeniedException.class, () -> aspect.enforceFacilityScope(point));
        verify(point, never()).proceed();
    }

    @Test
    void blocksStaffWhenDeviceLocationIsUnavailable() throws Throwable {
        assertThrows(FacilityGeozoneDeniedException.class, () -> aspect.enforceFacilityScope(point));
        verify(point, never()).proceed();
    }

    @Test
    void deniesUnassignedStaffWithoutAnActiveTemporaryOverride() throws Throwable {
        when(assignmentQuery.getSingleResult()).thenReturn(0L);

        assertThrows(FacilityAccessDeniedException.class, () -> aspect.enforceFacilityScope(point));
        verify(point, never()).proceed();
    }

    @Test
    void allowsTemporaryCoverageOverrideAndAuditsItsReason() throws Throwable {
        when(assignmentQuery.getSingleResult()).thenReturn(0L);
        UUID overrideId = UUID.randomUUID();
        when(overrideQuery.getResultList()).thenReturn(java.util.Collections.singletonList(new Object[]{overrideId,
                "Cover evening pharmacy shift", Instant.parse("2030-01-01T00:00:00Z")}));

        aspect.enforceFacilityScope(point);

        verify(point).proceed();
        verify(auditLogService).append(eq(staffId), eq(facilityId), eq("FACILITY_TEMP_ACCESS_USED"),
                eq("FacilityAccessOverride"), eq(overrideId.toString()), any(), any());
    }

    private void setLocation(double latitude, double longitude, double accuracy) {
        request.addHeader("X-Geofence-Latitude", String.valueOf(latitude));
        request.addHeader("X-Geofence-Longitude", String.valueOf(longitude));
        request.addHeader("X-Geofence-Accuracy", String.valueOf(accuracy));
    }

    private void authenticate() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                new AuthenticatedPrincipal(staffId, "test-session"), null, List.of()));
    }

    private static Query queryReturningList(List<?> value) {
        Query query = mock(Query.class);
        when(query.getResultList()).thenReturn((List) value);
        return query;
    }

    private static Query queryReturningSingle(Object value) {
        Query query = mock(Query.class);
        when(query.getSingleResult()).thenReturn(value);
        return query;
    }

    static class TestFacilityController {
        public Object read(@RequestParam("facilityId") UUID facilityId) {
            return Map.of();
        }
    }
}
