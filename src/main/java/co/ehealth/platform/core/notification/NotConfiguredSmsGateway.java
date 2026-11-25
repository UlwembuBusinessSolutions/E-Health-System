package co.ehealth.platform.core.notification;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

// Stand-in until an SMS service is connected (SmsGateway's own note). Logs
// that a message would have gone out, with the number masked, and reports
// NOT_CONFIGURED so callers can tell staff the SMS wasn't sent.
@Configuration
public class NotConfiguredSmsGateway {

    private static final Logger log = LoggerFactory.getLogger(NotConfiguredSmsGateway.class);

    @Bean
    @ConditionalOnMissingBean(SmsGateway.class)
    public SmsGateway smsGateway() {
        return (phoneNumber, message) -> {
            log.info("SMS not sent to {} - no SMS service is configured", mask(phoneNumber));
            return SmsGateway.Result.NOT_CONFIGURED;
        };
    }

    static String mask(String phoneNumber) {
        if (phoneNumber == null || phoneNumber.length() < 4) {
            return "****";
        }
        return "*".repeat(phoneNumber.length() - 4) + phoneNumber.substring(phoneNumber.length() - 4);
    }
}
