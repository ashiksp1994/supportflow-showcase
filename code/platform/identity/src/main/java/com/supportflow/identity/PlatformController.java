package com.supportflow.identity;

import com.supportflow.identity.PlatformSettings.ImageKind;
import com.supportflow.identity.PlatformSettings.Settings;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import com.supportflow.web.CurrentUser;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.time.Duration;
import java.time.ZoneId;
import java.util.Map;
import java.util.UUID;

/** The platform admin's settings and branding. Branding is public: the login page shows it before sign-in. */
@RestController
class PlatformController {

    /**
     * demo: public demo mode (Help page sign-up, shared logins, nightly reset banner); demoPassword: the shared demo
     * accounts' password, public on purpose in demo mode (null otherwise).
     */
    record Branding(String companyName, @Nullable String logoUrl, @Nullable String backgroundUrl, @Nullable String pictureUrl,
                    boolean demo, @Nullable String demoPassword, Legal legal) {
    }

    /** For the privacy and legal notices: who is responsible for this installation (the GDPR controller). */
    record Legal(String operator, @Nullable String contact, @Nullable String address) {
    }

    record SettingsRequest(@NotBlank @Size(max = 200) String companyName, @Nullable @Email @Size(max = 320) String supportEmail,
                           @NotBlank String timeZone, @NotNull Map<String, @Size(max = 500) String> integrations) {
    }

    private final PlatformSettings settings;
    private final InstallationSetup installation;

    private final DemoProperties demo;
    private final LegalProperties legal;
    private final SetupProperties setup;

    PlatformController(PlatformSettings settings, InstallationSetup installation, DemoProperties demo, SetupProperties setup,
                       LegalProperties legal) {
        this.legal = legal;
        this.settings = settings;
        this.installation = installation;
        this.demo = demo;
        this.setup = setup;
    }

    @GetMapping("/api/platform/branding")
    Branding getBranding() {
        UUID company = company();
        var versions = settings.imageVersions(company);
        java.util.function.Function<ImageKind, @Nullable String> url = kind -> versions.containsKey(kind)
                ? "/api/platform/images/" + kind + "?v=" + versions.get(kind).toEpochMilli() : null; // new upload = new URL
        var saved = settings.get(company);
        var responsible = new Legal(legal.operator() != null ? legal.operator() : saved.companyName(),
                legal.contact() != null ? legal.contact() : saved.supportEmail(), legal.address());
        return new Branding(saved.companyName(), url.apply(ImageKind.logo),
                url.apply(ImageKind.background), url.apply(ImageKind.picture), demo.enabled(),
                demo.enabled() ? setup.demoPassword() : null, responsible);
    }

    @GetMapping("/api/platform/images/{kind}")
    ResponseEntity<byte[]> getImage(@PathVariable ImageKind kind) {
        return settings.image(company(), kind)
                .map(i -> ResponseEntity.ok().contentType(MediaType.parseMediaType(i.contentType()))
                        .cacheControl(CacheControl.maxAge(Duration.ofDays(30)).cachePublic()) // URL changes with each upload
                        .header("X-Content-Type-Options", "nosniff")
                        .body(i.data()))
                .orElse(ResponseEntity.notFound().build());
    }

    @GetMapping("/api/platform/settings")
    @PreAuthorize("hasAnyRole('PLATFORM_ADMIN', 'SUPER_ADMIN')")
    Settings getSettings() {
        return settings.get(company());
    }

    @PutMapping("/api/platform/settings")
    @PreAuthorize("hasRole('PLATFORM_ADMIN')")
    Settings updateSettings(@AuthenticationPrincipal CurrentUser admin, @Valid @RequestBody SettingsRequest req) {
        try {
            ZoneId.of(req.timeZone());
        } catch (RuntimeException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown time zone");
        }
        return settings.update(company(), admin.id(), new Settings(req.companyName(), req.supportEmail(), req.timeZone(), req.integrations()));
    }

    @PutMapping(path = "/api/platform/images/{kind}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasRole('PLATFORM_ADMIN')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void uploadImage(@PathVariable ImageKind kind, @RequestParam("file") MultipartFile file) throws IOException {
        settings.saveImage(company(), kind, file.getContentType(), file.getBytes());
    }

    @DeleteMapping("/api/platform/images/{kind}")
    @PreAuthorize("hasRole('PLATFORM_ADMIN')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteImage(@PathVariable ImageKind kind) {
        settings.deleteImage(company(), kind);
    }

    private UUID company() {
        return installation.companyId()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Setup has not run yet"));
    }
}
