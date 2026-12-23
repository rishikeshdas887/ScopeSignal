package com.scopesignal.web;

import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.scopesignal.service.FeedbackService;
import com.scopesignal.service.InsightsService;
import com.scopesignal.web.dto.ModerationRequest;
import com.scopesignal.web.dto.SatisfactionSummary;
import com.scopesignal.web.dto.SessionInsights;

@RestController
@RequestMapping("/api")
public class InsightsController {

    private final InsightsService insightsService;
    private final FeedbackService feedbackService;

    public InsightsController(InsightsService insightsService, FeedbackService feedbackService) {
        this.insightsService = insightsService;
        this.feedbackService = feedbackService;
    }

    /** Public anonymous aggregate statistics only. No ids or individual records. */
    @GetMapping("/insights/satisfaction")
    public SatisfactionSummary satisfaction() {
        return insightsService.satisfaction();
    }

    /** Freelancer clarity analytics and scope ledger. Protected by the session token interceptor. */
    @GetMapping("/analyses/{id}/insights")
    public SessionInsights sessionInsights(@PathVariable String id) {
        return insightsService.sessionInsights(id);
    }

    @PostMapping("/insights/feedback/{feedbackId}/moderation")
    public Map<String, String> moderate(
            @PathVariable String feedbackId,
            @RequestHeader(name = "X-Moderation-Key", required = false) String key,
            @RequestBody(required = false) ModerationRequest request) {
        boolean moderated = request != null && Boolean.TRUE.equals(request.moderated());
        return feedbackService.moderate(feedbackId, key, moderated);
    }
}
