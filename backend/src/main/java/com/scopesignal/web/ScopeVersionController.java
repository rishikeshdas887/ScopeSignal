package com.scopesignal.web;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.scopesignal.model.ScopeVersion;
import com.scopesignal.service.InsightsService;
import com.scopesignal.web.dto.ScopeVersionComparison;

/** Freelancer-only scope version history. Protected by the session token interceptor. */
@RestController
@RequestMapping("/api/analyses/{id}/versions")
public class ScopeVersionController {

    private final InsightsService insightsService;

    public ScopeVersionController(InsightsService insightsService) {
        this.insightsService = insightsService;
    }

    @GetMapping
    public List<ScopeVersion> versions(@PathVariable String id) {
        return insightsService.versions(id);
    }

    @GetMapping("/compare")
    public ScopeVersionComparison compare(
            @PathVariable String id,
            @RequestParam(name = "from", required = false) String from,
            @RequestParam(name = "to", required = false) String to) {
        return insightsService.compare(id, from, to);
    }
}
