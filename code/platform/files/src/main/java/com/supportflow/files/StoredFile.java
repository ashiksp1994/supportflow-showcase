package com.supportflow.files;

import org.jspecify.annotations.Nullable;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.TenantId;

import java.time.Instant;
import java.util.UUID;

/** Metadata in Postgres; bytes in object storage under storageKey. */
@Entity
@Table(name = "stored_files")
class StoredFile {

    enum Status { PENDING, READY }

    @Id
    private UUID id = UUID.randomUUID();

    @TenantId
    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(nullable = false)
    private String ownerType;

    @Column(nullable = false)
    private String ownerId;

    @Column(nullable = false)
    private String fileName;

    @Column(nullable = false)
    private String contentType;

    private long sizeBytes;

    @Column(nullable = false)
    private String storageKey;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status = Status.PENDING;

    private @Nullable UUID uploadedBy;

    @Column(nullable = false)
    private Instant createdAt = Instant.now();

    @Version
    private Long version;

    protected StoredFile() {
    }

    StoredFile(String ownerType, String ownerId, String fileName, String contentType, long sizeBytes,
               String keyPrefix, @Nullable UUID uploadedBy) {
        this.ownerType = ownerType;
        this.ownerId = ownerId;
        this.fileName = fileName;
        this.contentType = contentType;
        this.sizeBytes = sizeBytes;
        this.storageKey = keyPrefix + "/" + ownerType + "/" + ownerId + "/" + id + "/" + fileName;
        this.uploadedBy = uploadedBy;
    }

    void markReady() { status = Status.READY; }
    boolean isReady() { return status == Status.READY; }
    UUID id() { return id; }
    String storageKey() { return storageKey; }
    String contentType() { return contentType; }
    long sizeBytes() { return sizeBytes; }
    String fileName() { return fileName; }

    FileView toView() {
        return new FileView(id, ownerType, ownerId, fileName, contentType, sizeBytes, isReady(), createdAt);
    }
}
