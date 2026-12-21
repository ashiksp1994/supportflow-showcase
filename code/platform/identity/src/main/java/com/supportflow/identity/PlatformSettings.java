package com.supportflow.identity;

import org.jspecify.annotations.Nullable;
import com.supportflow.identity.IdentityEvents.PlatformSettingsChanged;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.Arrays;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Company settings and login-page branding. Two small tables read by key, so plain SQL (JdbcTemplate) is simpler than
 * entities. The company id is passed in explicitly: the login page reads branding before anyone is signed in.
 */
@Service
class PlatformSettings {

    enum ImageKind { logo, background, picture }

    record Settings(String companyName, @Nullable String supportEmail, String timeZone, Map<String, String> integrations) {
    }

    record Image(String contentType, byte[] data, Instant updatedAt) {
    }

    static final long MAX_IMAGE_BYTES = 2 * 1024 * 1024;
    /** No SVG: it can carry scripts. Checked against the file's first bytes, not only the browser's claim. */
    private static final Map<String, byte[]> IMAGE_SIGNATURES = Map.of(
            "image/png", new byte[]{(byte) 0x89, 'P', 'N', 'G'},
            "image/jpeg", new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF},
            "image/webp", new byte[]{'R', 'I', 'F', 'F'});
    /** Placeholder fields shown on the settings page; used from Phase 12 (Integration). Never secrets. */
    static final Set<String> INTEGRATION_FIELDS = Set.of(
            "emailFromAddress", "emailInboundAddress", "aiProvider", "aiModel", "webhookUrl", "ssoProvider", "helpCenterUrl");

    private final JdbcTemplate jdbc;
    private final JsonMapper json;
    private final ApplicationEventPublisher events;

    PlatformSettings(JdbcTemplate jdbc, JsonMapper json, ApplicationEventPublisher events) {
        this.jdbc = jdbc;
        this.json = json;
        this.events = events;
    }

    @Transactional
    void createDefaults(UUID company, String companyName) {
        jdbc.update("insert into platform_settings (tenant_id, company_name) values (?, ?) on conflict do nothing", company, companyName);
        published(company, get(company));
    }

    void republish(UUID company) {
        published(company, get(company));
    }

    /** Every saved state goes out (outbox, then the compacted topic), so other services' copies follow. */
    private Settings published(UUID company, Settings s) {
        events.publishEvent(new PlatformSettingsChanged(company, s.companyName(), s.supportEmail(), s.timeZone(), s.integrations()));
        return s;
    }

    @Transactional(readOnly = true)
    Settings get(UUID company) {
        return jdbc.queryForObject("select company_name, support_email, time_zone, integrations from platform_settings where tenant_id = ?",
                (rs, n) -> new Settings(rs.getString(1), rs.getString(2), rs.getString(3),
                        json.readValue(rs.getString(4), new TypeReference<Map<String, String>>() {
                        })), company);
    }

    @Transactional
    Settings update(UUID company, UUID actor, Settings s) {
        Set<String> unknown = new java.util.HashSet<>(s.integrations().keySet());
        unknown.removeAll(INTEGRATION_FIELDS);
        if (!unknown.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown integration settings: " + unknown);
        }
        jdbc.update("update platform_settings set company_name = ?, support_email = ?, time_zone = ?, integrations = ?, "
                        + "updated_at = now() where tenant_id = ?",
                s.companyName().trim(), s.supportEmail(), s.timeZone(), json.writeValueAsString(s.integrations()), company);
        events.publishEvent(new IdentityEvents.PlatformSettingsSaved(company, actor));
        return published(company, get(company));
    }

    @Transactional(readOnly = true)
    Map<ImageKind, Instant> imageVersions(UUID company) {
        Map<ImageKind, Instant> versions = new java.util.EnumMap<>(ImageKind.class);
        jdbc.query("select kind, updated_at from platform_images where tenant_id = ?",
                rs -> { versions.put(ImageKind.valueOf(rs.getString(1)), rs.getTimestamp(2).toInstant()); }, company);
        return versions;
    }

    @Transactional(readOnly = true)
    Optional<Image> image(UUID company, ImageKind kind) {
        return jdbc.query("select content_type, data, updated_at from platform_images where tenant_id = ? and kind = ?",
                (rs, n) -> new Image(rs.getString(1), rs.getBytes(2), rs.getTimestamp(3).toInstant()), company, kind.name()).stream().findFirst();
    }

    @Transactional
    void saveImage(UUID company, ImageKind kind, @Nullable String contentType, byte[] data) {
        if (data.length == 0 || data.length > MAX_IMAGE_BYTES) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Images must be between 1 byte and 2 MB");
        }
        byte[] signature = contentType == null ? null : IMAGE_SIGNATURES.get(contentType);
        if (signature == null || data.length < signature.length
                || !Arrays.equals(Arrays.copyOf(data, signature.length), signature)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Use a PNG, JPEG or WebP image");
        }
        jdbc.update("insert into platform_images (tenant_id, kind, content_type, data) values (?, ?, ?, ?) "
                + "on conflict (tenant_id, kind) do update set content_type = excluded.content_type, data = excluded.data, "
                + "updated_at = now()", company, kind.name(), contentType, data);
    }

    @Transactional
    void deleteImage(UUID company, ImageKind kind) {
        jdbc.update("delete from platform_images where tenant_id = ? and kind = ?", company, kind.name());
    }
}
