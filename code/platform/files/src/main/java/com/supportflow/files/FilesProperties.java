package com.supportflow.files;

import org.jspecify.annotations.Nullable;
import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.unit.DataSize;
import org.springframework.validation.annotation.Validated;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Set;

/**
 * Works with AWS S3 (leave endpoint/keys empty: region + IAM role) or any S3-compatible store
 * such as Cloudflare R2 or RustFS (set endpoint, keys, and usually path-style-access).
 */
@Validated
@ConfigurationProperties("supportflow.files")
public record FilesProperties(
        @NotBlank String bucket,
        @DefaultValue("us-east-1") String region,
        @Nullable URI endpoint,
        /** Address browsers use for presigned URLs, when it differs from {@code endpoint} (e.g. app in a container: endpoint
         * http://object-storage:9000, browser http://localhost:9000). Defaults to {@code endpoint}. */
        @Nullable URI publicEndpoint,
        @Nullable String accessKey,
        @Nullable String secretKey,
        @DefaultValue("false") boolean pathStyleAccess,
        @DefaultValue("false") boolean createBucket,
        @DefaultValue({}) List<String> corsAllowedOrigins,
        @DefaultValue("10m") Duration uploadUrlTtl,
        @DefaultValue("5m") Duration downloadUrlTtl,
        @DefaultValue("25MB") DataSize maxSize,
        @DefaultValue({"application/pdf", "image/png", "image/jpeg", "image/webp", "text/plain", "text/csv", "application/json"})
        Set<String> allowedContentTypes) {
}
