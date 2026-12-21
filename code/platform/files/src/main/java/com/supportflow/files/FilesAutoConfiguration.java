package com.supportflow.files;

import com.supportflow.tenancy.TenancyAutoConfiguration;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurationPackage;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.checksums.RequestChecksumCalculation;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.core.checksums.ResponseChecksumValidation;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.BucketAlreadyOwnedByYouException;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

import java.net.URI;

@AutoConfiguration(after = TenancyAutoConfiguration.class)
@AutoConfigurationPackage
@ComponentScan
@EnableConfigurationProperties(FilesProperties.class)
public class FilesAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    S3Client s3Client(FilesProperties props) {
        var builder = S3Client.builder()
                .region(Region.of(props.region()))
                .credentialsProvider(credentials(props))
                .forcePathStyle(props.pathStyleAccess())
                // only send checksums when S3 requires them: many S3-compatible stores reject the newer defaults
                .requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED)
                .responseChecksumValidation(ResponseChecksumValidation.WHEN_REQUIRED);
        if (props.endpoint() != null) {
            builder.endpointOverride(props.endpoint());
        }
        return builder.build();
    }

    @Bean
    @ConditionalOnMissingBean
    S3Presigner s3Presigner(FilesProperties props) {
        var builder = S3Presigner.builder()
                .region(Region.of(props.region()))
                .credentialsProvider(credentials(props))
                .serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(props.pathStyleAccess()).build());
        URI endpoint = props.publicEndpoint() != null ? props.publicEndpoint() : props.endpoint();
        if (endpoint != null) {
            builder.endpointOverride(endpoint);
        }
        return builder.build();
    }

    /** Dev/test convenience. In production create the bucket, its CORS rule and a lifecycle rule for abandoned uploads up front. */
    @Bean
    @ConditionalOnBooleanProperty("supportflow.files.create-bucket")
    ApplicationRunner createBucket(S3Client s3, FilesProperties props) {
        return args -> {
            var log = LoggerFactory.getLogger(FilesAutoConfiguration.class);
            try {
                s3.createBucket(b -> b.bucket(props.bucket()));
                log.info("Created bucket {}", props.bucket());
            } catch (BucketAlreadyOwnedByYouException ignored) {
                // already there
            } catch (SdkClientException e) {
                // Storage is optional in dev (compose profile "storage"): start anyway; uploads fail until it runs.
                log.warn("Object storage unreachable ({}); attachments won't work until it is started", e.getMessage());
                return;
            }
            if (!props.corsAllowedOrigins().isEmpty()) {
                // Browsers upload straight to the bucket (another origin), so the bucket must allow our web app.
                s3.putBucketCors(b -> b.bucket(props.bucket()).corsConfiguration(c -> c.corsRules(r -> r
                        .allowedOrigins(props.corsAllowedOrigins())
                        .allowedMethods("PUT", "GET")
                        .allowedHeaders("*")
                        .maxAgeSeconds(3600))));
            }
        };
    }

    private static AwsCredentialsProvider credentials(FilesProperties props) {
        return props.accessKey() != null
                ? StaticCredentialsProvider.create(AwsBasicCredentials.create(props.accessKey(), props.secretKey()))
                : DefaultCredentialsProvider.builder().build(); // env vars, IAM role, ~/.aws, ...
    }
}
