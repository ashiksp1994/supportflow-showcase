package com.supportflow.identity;

import com.supportflow.tenancy.TenantContext;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
public class TenantService {

    /** Lowercase letters, digits and single hyphens, 3-40 chars: safe in URLs and subdomains. */
    public static final Pattern SLUG = Pattern.compile("^[a-z0-9](?:-?[a-z0-9]){2,39}$");

    private final TenantRepository tenants;

    TenantService(TenantRepository tenants) {
        this.tenants = tenants;
    }

    /** Creates a tenant with a caller-chosen id, so the caller can bind TenantContext before the transaction starts. */
    @Transactional
    public TenantInfo create(UUID id, String slug, String name) {
        if (!SLUG.matcher(slug).matches()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid tenant slug");
        }
        if (tenants.existsBySlug(slug)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Tenant slug already taken");
        }
        return tenants.save(new Tenant(id, slug, name)).toInfo();
    }

    @Transactional(readOnly = true)
    public Optional<TenantInfo> findActiveById(UUID id) {
        return tenants.findById(id).map(Tenant::toInfo).filter(TenantInfo::active);
    }

    @Transactional(readOnly = true)
    public Optional<TenantInfo> findActiveBySlug(String slug) {
        return tenants.findBySlug(slug).map(Tenant::toInfo).filter(TenantInfo::active);
    }
}
