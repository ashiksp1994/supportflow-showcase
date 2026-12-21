package com.supportflow.tickets;

import org.springframework.security.access.prepost.PreAuthorize;
import com.supportflow.files.FileStorage;
import com.supportflow.files.FileStorage.NewUpload;
import com.supportflow.files.FileStorage.UploadSlot;
import com.supportflow.files.FileView;
import com.supportflow.web.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;
import java.util.List;
import java.util.UUID;

/**
 * Requirement TK-1. The files module stores bytes; this controller decides WHO may attach to WHICH ticket
 * (anyone who can see the ticket) — exactly the split from Phase 3: generic module, product-specific rules.
 */
@RestController
@PreAuthorize("hasAnyRole('CUSTOMER', 'AGENT', 'SUPERVISOR', 'TENANT_ADMIN')") // the help desk; setup admins don't take part
@RequestMapping("/api/tickets/{ticketId}/attachments")
class TicketAttachmentController {

    private static final String OWNER = "ticket";

    record PrepareAttachmentRequest(@NotBlank @Size(max = 255) String fileName, @NotBlank String contentType,
                                    @Positive long sizeBytes) {
    }

    record DownloadLink(URI url) {
    }

    private final TicketService tickets;
    private final FileStorage files;

    private final boolean demo;

    TicketAttachmentController(TicketService tickets, FileStorage files, @Value("${supportflow.demo.enabled:false}") boolean demo) {
        this.tickets = tickets;
        this.files = files;
        this.demo = demo;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    UploadSlot prepareAttachment(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID ticketId,
                                 @Valid @RequestBody PrepareAttachmentRequest req) {
        if (demo) { // a public demo would store anyone's files: off
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Attachments are turned off in the demo");
        }
        tickets.checkAccess(user, ticketId);
        return files.prepareUpload(new NewUpload(OWNER, ticketId.toString(), req.fileName(), req.contentType(),
                req.sizeBytes(), user.id()));
    }

    @PostMapping("/{fileId}/confirm")
    FileView confirmAttachment(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID ticketId, @PathVariable UUID fileId) {
        requireFileOfTicket(user, ticketId, fileId);
        return files.confirmUpload(fileId);
    }

    @GetMapping
    List<FileView> listAttachments(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID ticketId) {
        tickets.checkAccess(user, ticketId);
        return files.list(OWNER, ticketId.toString()).stream().filter(FileView::ready).toList();
    }

    /** Returns a short-lived link instead of redirecting: a browser link can't carry our Authorization header. */
    @GetMapping("/{fileId}/download")
    DownloadLink getAttachmentDownload(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID ticketId,
                                       @PathVariable UUID fileId) {
        requireFileOfTicket(user, ticketId, fileId);
        return new DownloadLink(files.downloadUrl(fileId));
    }

    private void requireFileOfTicket(CurrentUser user, UUID ticketId, UUID fileId) {
        tickets.checkAccess(user, ticketId);
        files.find(fileId)
                .filter(f -> f.ownerType().equals(OWNER) && f.ownerId().equals(ticketId.toString()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Attachment not found"));
    }
}
