package co.ehealth.platform.core.notification;

import co.ehealth.platform.core.tenant.OrganizationSmsSettingsService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class SmsFlowGatewayTest {
    private static final String BASE = "https://portal.smsflow.co.za/api/integration";
    private final OrganizationSmsSettingsService settings = mock(OrganizationSmsSettingsService.class);
    private MockRestServiceServer server;
    private SmsFlowGateway gateway;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://portal.smsflow.co.za");
        server = MockRestServiceServer.bindTo(builder).build();
        gateway = new SmsFlowGateway(settings, builder.build());
        when(settings.resolveForCurrentTenant()).thenReturn(Optional.of(
                new OrganizationSmsSettingsService.Credentials("test-client", "test-secret")));
    }

    private void authenticate() {
        String encoded = Base64.getEncoder().encodeToString("test-client:test-secret".getBytes(StandardCharsets.UTF_8));
        server.expect(requestTo(BASE + "/authentication")).andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Basic " + encoded))
                .andRespond(withSuccess("{\"token\":\"test-bearer-token\",\"expiresInMinutes\":120}", MediaType.APPLICATION_JSON));
    }

    @Test
    void authenticatesAndSendsExactlyOneTokenToTheNormalizedDestination() {
        authenticate();
        server.expect(requestTo(BASE + "/BulkMessages")).andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer test-bearer-token"))
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(content().json("""
                        {"SendOptions":{"startDeliveryUtc":null,"campaignName":"Patient notifications","checkOptOuts":true},
                         "messages":[{"destination":"27821234567","content":"Clinic: your queue token is A004."}]}
                        """, true))
                .andRespond(withSuccess("""
                        {"statusCode":200,"sendResponse":{"messages":1,"eventId":123,"errorReport":[]},"errors":null}
                        """, MediaType.APPLICATION_JSON));

        assertEquals(SmsGateway.Result.SENT, gateway.send("+27821234567", "Clinic: your queue token is A004."));
        server.verify();
    }

    @Test
    void disabledOrUnconfiguredTenantMakesNoHttpRequests() {
        when(settings.resolveForCurrentTenant()).thenReturn(Optional.empty());
        assertEquals(SmsGateway.Result.NOT_CONFIGURED, gateway.send("+27821234567", "Token A004"));
        server.verify();
    }

    @Test
    void invalidCredentialsDoNotAttemptToSend() {
        server.expect(requestTo(BASE + "/authentication")).andRespond(withStatus(HttpStatus.UNAUTHORIZED));
        assertEquals(SmsGateway.Result.FAILED, gateway.send("+27821234567", "Token A004"));
        server.verify();
    }

    @Test
    void missingAuthenticationTokenDoesNotAttemptToSend() {
        server.expect(requestTo(BASE + "/authentication"))
                .andRespond(withSuccess("{\"token\":null}", MediaType.APPLICATION_JSON));
        assertEquals(SmsGateway.Result.FAILED, gateway.send("+27821234567", "Token A004"));
        server.verify();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"statusCode\":200,\"errors\":[{\"errorCode\":\"InsufficientCredits\"}],\"sendResponse\":{\"messages\":1}}",
            "{\"statusCode\":200,\"sendResponse\":{\"messages\":1,\"errorReport\":[{\"errorCode\":\"OptOut\"}]}}",
            "{\"statusCode\":200,\"sendResponse\":{\"messages\":0,\"errorReport\":[]}}",
            "{\"statusCode\":400,\"sendResponse\":{\"messages\":1}}",
            "{}"
    })
    void http200AloneDoesNotCountAsAnAcceptedSms(String body) {
        authenticate();
        server.expect(requestTo(BASE + "/BulkMessages")).andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
        assertEquals(SmsGateway.Result.FAILED, gateway.send("+27821234567", "Token A004"));
        server.verify();
    }

    @Test
    void sendTimeoutIsNotRetried() {
        authenticate();
        server.expect(requestTo(BASE + "/BulkMessages")).andRespond(withException(new IOException("Read timed out")));
        assertEquals(SmsGateway.Result.FAILED, gateway.send("+27821234567", "Token A004"));
        server.verify();
    }

    @Test
    void invalidDestinationMakesNoHttpRequests() {
        assertEquals(SmsGateway.Result.FAILED, gateway.send("0821234567", "Token A004"));
        server.verify();
    }
}
