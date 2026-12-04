package co.ehealth.platform.facility;

import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class FacilityGeozoneTest {

    @Test
    void allowsAccurateDevicePositionInsideConfiguredRadiusAndRejectsOutside() {
        UUID facilityId = UUID.randomUUID();
        EntityManager entityManager = mock(EntityManager.class);
        Query query = mock(Query.class);
        when(entityManager.createNativeQuery(anyString())).thenReturn(query);
        when(query.setParameter("facilityId", facilityId)).thenReturn(query);
        when(query.getSingleResult()).thenReturn(new Object[]{
                BigDecimal.valueOf(-25.7479), BigDecimal.valueOf(28.2293), 500
        });
        FacilityAccess access = new FacilityAccess(entityManager);

        assertTrue(access.isWithinGeozone(facilityId, -25.7485, 28.2293, 20.0));
        assertFalse(access.isWithinGeozone(facilityId, -25.7600, 28.2293, 20.0));
        assertFalse(access.isWithinGeozone(facilityId, null, 28.2293, 20.0));
    }

    @Test
    void failsClosedWhenFacilityHasNoGeozoneConfigured() {
        UUID facilityId = UUID.randomUUID();
        EntityManager entityManager = mock(EntityManager.class);
        Query query = mock(Query.class);
        when(entityManager.createNativeQuery(anyString())).thenReturn(query);
        when(query.setParameter("facilityId", facilityId)).thenReturn(query);
        when(query.getSingleResult()).thenReturn(new Object[]{null, null, null});
        FacilityAccess access = new FacilityAccess(entityManager);

        assertFalse(access.isWithinGeozone(facilityId, -25.7479, 28.2293, 5.0));
    }
}
