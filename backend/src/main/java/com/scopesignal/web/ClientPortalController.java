package com.scopesignal.web;

import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.scopesignal.service.ClientPortalService;
import com.scopesignal.service.FeedbackService;
import com.scopesignal.web.dto.ClientDraftView;
import com.scopesignal.web.dto.ClientPortalView;
import com.scopesignal.web.dto.ClientSubmissionRequest;
import com.scopesignal.web.dto.DraftSaveRequest;
import com.scopesignal.web.dto.FeedbackSubmitRequest;
import org.springframework.web.bind.annotation.PutMapping;

/** Public client portal. Protected only by the invitation token. No freelancer session access. */
@RestController
@RequestMapping("/api/client/{token}")
public class ClientPortalController {

    private final ClientPortalService portalService;
    private final FeedbackService feedbackService;

    public ClientPortalController(ClientPortalService portalService, FeedbackService feedbackService) {
        this.portalService = portalService;
        this.feedbackService = feedbackService;
    }

    @GetMapping
    public ClientPortalView view(@PathVariable String token) {
        return portalService.getPortal(token);
    }

    @PutMapping("/draft")
    public ClientDraftView saveDraft(
            @PathVariable String token, @RequestBody(required = false) DraftSaveRequest request) {
        return portalService.saveDraft(token, request);
    }

    @PostMapping("/responses")
    public ResponseEntity<Map<String, String>> submitResponse(
            @PathVariable String token, @RequestBody(required = false) ClientSubmissionRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(portalService.submitResponse(token, request));
    }

    @PostMapping("/feedback")
    public ResponseEntity<Map<String, String>> submitFeedback(
            @PathVariable String token, @RequestBody(required = false) FeedbackSubmitRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(feedbackService.submit(token, request));
    }
}
