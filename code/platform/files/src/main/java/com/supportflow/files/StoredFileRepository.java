package com.supportflow.files;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

interface StoredFileRepository extends JpaRepository<StoredFile, UUID> {

    List<StoredFile> findByOwnerTypeAndOwnerIdOrderByCreatedAt(String ownerType, String ownerId);
}
