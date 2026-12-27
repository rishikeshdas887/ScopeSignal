package com.scopesignal.web;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.scopesignal.model.InvitationAuditEvent;
import com.scopesignal.service.InvitationService;
import com.scopesignal.web.dto.CreatedInvitation;
import com.scopesignal.web.dto.InvitationCreateRequest;
import com.scopesignal.web.dto.InvitationView;
import com.scopesignal.web.dto.RoundPublishRequest;

/** Freelancer invitation management. Protected by the existing session token interceptor. */
@RestController
@RequestMapping("/api/analyses/{id}/invitations")
public class InvitationController {

    private final InvitationService invitationService;

    public InvitationController(InvitationService invitationService) {
        this.invitationService = invitationService;
    }

    @PostMapping
    public ResponseEntity<CreatedInvitation> create(
            @PathVariable String id, @RequestBody(required = false) InvitationCreateRequest request) {
        CreatedInvitation created = invitationService.create(id, request == null ? null : request.expiresInDays());
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping
    public List<InvitationView> list(@PathVariable String id) {
        return invitationService.list(id);
    }

    @PostMapping("/{invitationId}/revoke")
    public InvitationView revoke(@PathVariable String id, @PathVariable String invitationId) {
        return invitationService.revoke(id, invitationId);
    }

    @PostMapping("/{invitationId}/request-feedback")
    public InvitationView requestFeedback(@PathVariable String id, @PathVariable String invitationId) {
        return invitationService.requestFeedback(id, invitationId);
    }

    @PostMapping("/{invitationId}/rounds")
    public InvitationView publishRound(@PathVariable String id, @PathVariable String invitationId,
                                       @RequestBody(required = false) RoundPublishRequest request) {
        return invitationService.publishRound(id, invitationId, request == null ? null : request.questionIds());
    }

    @GetMapping("/{invitationId}/history")
    public List<InvitationAuditEvent> history(@PathVariable String id, @PathVariable String invitationId) {
        return invitationService.history(id, invitationId);
    }
}
