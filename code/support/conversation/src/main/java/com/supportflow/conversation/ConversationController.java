package com.supportflow.conversation;

import org.springframework.security.access.prepost.PreAuthorize;
import com.supportflow.conversation.ConversationService.MessageView;
import com.supportflow.web.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** Same URLs as before the split; the gateway sends /api/tickets/{id}/messages here. */
@RestController
@PreAuthorize("hasAnyRole('CUSTOMER', 'AGENT', 'SUPERVISOR', 'TENANT_ADMIN')") // the help desk; setup admins don't take part
class ConversationController {

    record PostMessageRequest(@NotBlank @Size(max = 20000) String body, boolean internal) {
    }

    private final ConversationService conversation;

    ConversationController(ConversationService conversation) {
        this.conversation = conversation;
    }

    @GetMapping("/api/me/messages")
    List<ConversationService.ExportedMessage> myMessages(@AuthenticationPrincipal CurrentUser user) {
        return conversation.exportFor(user);
    }

    @GetMapping("/api/tickets/{id}/messages")
    List<MessageView> listMessages(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID id) {
        return conversation.messages(user, id);
    }

    @PostMapping("/api/tickets/{id}/messages")
    @ResponseStatus(HttpStatus.CREATED)
    MessageView postMessage(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID id,
                            @Valid @RequestBody PostMessageRequest req) {
        return conversation.post(user, id, req.body(), req.internal());
    }
}
