package com.scopesignal.web;

import java.nio.charset.StandardCharsets;
import java.util.List;

import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.scopesignal.model.ScopeSignOff;
import com.scopesignal.model.ScopeVersion;
import com.scopesignal.service.InsightsService;
import com.scopesignal.service.ScopeSignOffService;
import com.scopesignal.web.dto.ScopeSignOffRequest;
import com.scopesignal.web.dto.ScopeVersionComparison;

/** Freelancer-only scope version history, comparison, sign-off and impact export. */
@RestController
@RequestMapping("/api/analyses/{id}/versions")
public class ScopeVersionController {

    private static final MediaType TEXT_MARKDOWN = new MediaType("text", "markdown", StandardCharsets.UTF_8);

    private final InsightsService insightsService;
    private final ScopeSignOffService signOffService;

    public ScopeVersionController(InsightsService insightsService, ScopeSignOffService signOffService) {
        this.insightsService = insightsService;
        this.signOffService = signOffService;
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

    @GetMapping("/{versionId}/signoffs")
    public List<ScopeSignOff> signOffs(@PathVariable String id, @PathVariable String versionId) {
        return signOffService.list(id, versionId);
    }

    @PostMapping("/{versionId}/signoffs")
    public ResponseEntity<ScopeSignOff> signOff(
            @PathVariable String id,
            @PathVariable String versionId,
            @RequestBody(required = false) ScopeSignOffRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(signOffService.create(id, versionId, request));
    }

    @GetMapping("/impact-report")
    public ResponseEntity<String> impactReport(
            @PathVariable String id,
            @RequestParam(name = "from", required = false) String from,
            @RequestParam(name = "to", required = false) String to) {
        String markdown = signOffService.impactReport(id, from, to);
        String filename = "scopesignal-impact-report-" + safe(from, "first") + "-to-" + safe(to, "latest") + ".md";
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(TEXT_MARKDOWN);
        headers.setContentDisposition(ContentDisposition.attachment().filename(filename).build());
        headers.set(HttpHeaders.CACHE_CONTROL, "no-store");
        return new ResponseEntity<>(markdown, headers, HttpStatus.OK);
    }

    private static String safe(String value, String fallback) {
        if (value == null || value.isBlank()) {
            return fallback;
        }
        String clean = value.replaceAll("[^A-Za-z0-9._-]", "");
        return clean.isEmpty() ? fallback : clean.substring(0, Math.min(40, clean.length()));
    }
}
