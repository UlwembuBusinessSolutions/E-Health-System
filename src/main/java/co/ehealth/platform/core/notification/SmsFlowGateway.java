package co.ehealth.platform.core.notification;

import co.ehealth.platform.core.tenant.OrganizationSmsSettingsService;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.time.Duration;
import java.util.List;

@Component
public class SmsFlowGateway implements SmsGateway {
    private static final Logger log = LoggerFactory.getLogger(SmsFlowGateway.class);
    private static final String BASE_URL = "https://portal.smsflow.co.za";
    private final OrganizationSmsSettingsService settings;
    private final RestClient client;

    @Autowired
    public SmsFlowGateway(OrganizationSmsSettingsService settings, RestClient.Builder builder) {
        this(settings, buildClient(builder));
    }

    SmsFlowGateway(OrganizationSmsSettingsService settings, RestClient client) {
        this.settings = settings;
        this.client = client;
    }

    private static RestClient buildClient(RestClient.Builder builder) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        factory.setReadTimeout(Duration.ofSeconds(10));
        return builder.baseUrl(BASE_URL).requestFactory(factory).build();
    }

    @Override
    public Result send(String phoneNumber, String message) {
        try {
            var resolved = settings.resolveForCurrentTenant();
            if (resolved.isEmpty()) return Result.NOT_CONFIGURED;
            if (phoneNumber == null || !phoneNumber.matches("\\+27[6-8]\\d{8}")
                    || message == null || message.isBlank() || message.length() > 1600) {
                return Result.FAILED;
            }
            var credentials = resolved.get();
            JsonNode auth = client.get().uri("/api/integration/authentication")
                    .headers(headers -> headers.setBasicAuth(credentials.clientId(), credentials.clientSecret()))
                    .retrieve().body(JsonNode.class);
            String token = auth == null ? "" : auth.path("token").asText("");
            if (token.isBlank()) {
                log.warn("SMSFlow authentication returned no token");
                return Result.FAILED;
            }

            // Authenticate per send, so credential changes and tenant switches take effect immediately.
            // Never automatically retry a POST: a timeout can occur after SMSFlow accepts the SMS.
            JsonNode response = client.post().uri("/api/integration/BulkMessages")
                    .headers(headers -> headers.setBearerAuth(token))
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(new SendRequest(new SendOptions(null, "Patient notifications", true),
                            List.of(new Message(phoneNumber.substring(1), message))))
                    .retrieve().body(JsonNode.class);
            if (response == null || response.path("statusCode").asInt() != 200
                    || hasErrors(response.path("errors"))
                    || response.path("sendResponse").path("messages").asInt() != 1
                    || hasErrors(response.path("sendResponse").path("errorReport"))) {
                log.warn("SMSFlow did not confirm acceptance of the SMS");
                return Result.FAILED;
            }
            log.info("SMSFlow accepted SMS; eventId={}", response.path("sendResponse").path("eventId").asText());
            return Result.SENT;
        } catch (RestClientResponseException ex) {
            // Provider bodies can contain message content. Log only the status, never the body or credentials.
            log.warn("SMSFlow request failed with HTTP {}", ex.getStatusCode().value());
            return Result.FAILED;
        } catch (RuntimeException ex) {
            log.warn("SMSFlow request could not be completed ({})", ex.getClass().getSimpleName());
            return Result.FAILED;
        }
    }

    private static boolean hasErrors(JsonNode value) {
        return !value.isMissingNode() && !value.isNull() && !(value.isArray() && value.isEmpty());
    }

    private record SendRequest(@JsonProperty("SendOptions") SendOptions sendOptions, List<Message> messages) {}
    private record SendOptions(String startDeliveryUtc, String campaignName, boolean checkOptOuts) {}
    private record Message(String destination, String content) {}
}
