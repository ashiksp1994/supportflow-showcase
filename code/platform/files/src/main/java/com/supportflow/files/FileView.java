package com.supportflow.files;

import java.time.Instant;
import java.util.UUID;

public record FileView(UUID id, String ownerType, String ownerId, String fileName, String contentType,
                       long sizeBytes, boolean ready, Instant createdAt) {
}
