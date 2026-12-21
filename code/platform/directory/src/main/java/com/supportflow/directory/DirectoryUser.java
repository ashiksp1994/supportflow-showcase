package com.supportflow.directory;

import org.jspecify.annotations.Nullable;
import com.supportflow.web.Role;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.TenantId;

import java.util.UUID;

@Entity
@Table(name = "directory_users")
class DirectoryUser {

    @Id
    private UUID id;

    @TenantId
    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    private String username;
    private @Nullable String email;
    private String name;

    @Enumerated(EnumType.STRING)
    private Role role;

    protected DirectoryUser() {
    }

    DirectoryUser(UUID id) {
        this.id = id;
    }

    void update(String username, String email, String name, Role role) {
        this.username = username;
        this.email = email;
        this.name = name;
        this.role = role;
    }

    Person toPerson() {
        return new Person(id, username, email, name, role);
    }
}
