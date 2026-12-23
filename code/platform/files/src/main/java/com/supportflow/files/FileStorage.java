package com.supportflow.files;

import org.jspecify.annotations.Nullable;
import com.supportflow.tenancy.TenantContext;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Direct-to-storage uploads. The browser never sends file bytes through our server:
 * <ol>
 *   <li>{@link #prepareUpload}: we validate, record a PENDING file and hand out a short-lived signed PUT URL.</li>
 *   <li>The client PUTs the bytes straight to S3 with the returned headers (size and type are part of the signature).</li>
 *   <li>{@link #confirmUpload}: we check the object really exists with the declared size, then mark it READY.</li>
 * </ol>
 * Who may attach files to what is the caller's decision: this module only guarantees tenant isolation.
 */
@Service
public class FileStorage {

    public record NewUpload(String ownerType, String ownerId, String fileName, String contentType,
                            long sizeBytes, @Nullable UUID uploadedBy) {
    }

    public record UploadSlot(UUID fileId, URI url, Map<String, String> requiredHeaders, Instant expiresAt) {
    }

    private final StoredFileRepository files;
    private final S3Client s3;
    private final S3Presigner presigner;
    private final FilesProperties props;

    FileStorage(StoredFileRepository files, S3Client s3, S3Presigner presigner, FilesProperties props) {
        this.files = files;
        this.s3 = s3;
        this.presigner = presigner;
        this.props = props;
    }

    @Transactional
    public UploadSlot prepareUpload(NewUpload upload) {
        String contentType = upload.contentType().trim().toLowerCase();
        if (!props.allowedContentTypes().contains(contentType)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "File type not allowed: " + contentType);
        }
        if (upload.sizeBytes() <= 0 || upload.sizeBytes() > props.maxSize().toBytes()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "File size must be 1 byte to " + props.maxSize());
        }
        String tenantPrefix = TenantContext.current().orElseThrow().toString();
        StoredFile file = files.save(new StoredFile(upload.ownerType(), upload.ownerId(), safeName(upload.fileName()),
                contentType, upload.sizeBytes(), tenantPrefix, upload.uploadedBy()));

        var presigned = presigner.presignPutObject(p -> p
                .signatureDuration(props.uploadUrlTtl())
                .putObjectRequest(o -> o.bucket(props.bucket()).key(file.storageKey())
                        .contentType(contentType).contentLength(upload.sizeBytes())));
        return new UploadSlot(file.id(), toUri(presigned.url()), Map.of("Content-Type", contentType),
                presigned.expiration());
    }

    @Transactional
    public FileView confirmUpload(UUID fileId) {
        StoredFile file = load(fileId);
        if (!file.isReady()) {
            HeadObjectResponse head;
            try {
                head = s3.headObject(h -> h.bucket(props.bucket()).key(file.storageKey()));
            } catch (NoSuchKeyException e) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "File was not uploaded");
            }
            if (head.contentLength() != file.sizeBytes()) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Uploaded size does not match");
            }
            file.markReady();
        }
        return file.toView();
    }

    @Transactional(readOnly = true)
    public URI downloadUrl(UUID fileId) {
        StoredFile file = load(fileId);
        if (!file.isReady()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "File upload not confirmed");
        }
        var presigned = presigner.presignGetObject(p -> p
                .signatureDuration(props.downloadUrlTtl())
                .getObjectRequest(g -> g.bucket(props.bucket()).key(file.storageKey())
                        // force download instead of rendering in the browser (stops uploaded HTML/SVG running as our site)
                        .responseContentDisposition("attachment; filename=\"" + file.fileName() + "\"")
                        .responseContentType(file.contentType())));
        return toUri(presigned.url());
    }

    @Transactional(readOnly = true)
    public Optional<FileView> find(UUID fileId) {
        return files.findById(fileId).map(StoredFile::toView);
    }

    @Transactional(readOnly = true)
    public List<FileView> list(String ownerType, String ownerId) {
        return files.findByOwnerTypeAndOwnerIdOrderByCreatedAt(ownerType, ownerId).stream()
                .map(StoredFile::toView).toList();
    }

    /** Retention/erasure: the owner is gone, so are its files (object first: a leftover row is harmless, a leftover object is not). */
    @Transactional
    public void deleteAll(String ownerType, String ownerId) {
        for (StoredFile file : files.findByOwnerTypeAndOwnerIdOrderByCreatedAt(ownerType, ownerId)) {
            s3.deleteObject(d -> d.bucket(props.bucket()).key(file.storageKey()));
            files.delete(file);
        }
    }

    private StoredFile load(UUID fileId) {
        return files.findById(fileId) // tenant-filtered: another tenant's file is simply "not found"
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "File not found"));
    }

    /** Keep names safe as S3 keys and in Content-Disposition headers. */
    static String safeName(String name) {
        String cleaned = name.replaceAll("[^A-Za-z0-9._-]", "_");
        cleaned = cleaned.replaceAll("^\\.+", "");
        if (cleaned.isBlank()) {
            cleaned = "file";
        }
        return cleaned.length() > 120 ? cleaned.substring(cleaned.length() - 120) : cleaned;
    }

    private static URI toUri(java.net.URL url) {
        try {
            return url.toURI();
        } catch (java.net.URISyntaxException e) {
            throw new IllegalStateException(e);
        }
    }
}
