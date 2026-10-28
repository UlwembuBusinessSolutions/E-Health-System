package com.company.fingerprint.config;

import com.company.fingerprint.storage.CachingTemplateStorage;
import com.company.fingerprint.storage.LocalTemplateStorage;
import com.company.fingerprint.storage.S3TemplateStorage;
import com.company.fingerprint.storage.TemplateStorage;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;

import java.nio.file.Path;

/**
 * Builds the storage chain:  local disk cache  ->  S3 (or a local folder in development).
 *
 * AWS credentials are NOT in this code. The SDK finds them automatically from, in order:
 * environment variables (AWS_ACCESS_KEY_ID / AWS_SECRET_ACCESS_KEY), the
 * ~/.aws/credentials file of the service account, or an IAM role.
 */
@Configuration
public class StorageConfig {

    @Bean
    public TemplateStorage templateStorage(FingerprintProperties props) {
        TemplateStorage primary = switch (props.storage()) {
            case "s3" -> {
                S3Client client = S3Client.builder()
                        .region(Region.of(props.s3().region()))
                        .build();
                yield new S3TemplateStorage(client, props.s3().bucket(), props.s3().kmsKeyId());
            }
            case "local" -> new LocalTemplateStorage(Path.of(props.localStoragePath()));
            default -> throw new IllegalStateException("fingerprint.storage must be 's3' or 'local'");
        };
        return new CachingTemplateStorage(primary, Path.of(props.cacheDir()));
    }
}
