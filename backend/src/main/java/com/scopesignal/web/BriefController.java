package com.scopesignal.web;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.scopesignal.error.ApiException;
import com.scopesignal.model.ScopeBrief;
import com.scopesignal.service.BriefService;
import com.scopesignal.web.dto.BriefUpdateRequest;

@RestController
@RequestMapping("/api/analyses/{id}")
public class BriefController {

    private static final MediaType TEXT_MARKDOWN = new MediaType("text", "markdown", StandardCharsets.UTF_8);

    private final BriefService briefService;

    public BriefController(BriefService briefService) {
        this.briefService = briefService;
    }

    @GetMapping("/brief")
    public ScopeBrief getBrief(@PathVariable String id) {
        return briefService.getBrief(id);
    }

    @PutMapping("/brief")
    public ScopeBrief updateBrief(@PathVariable String id, @RequestBody(required = false) BriefUpdateRequest request) {
        return briefService.update(id, request);
    }

    @PostMapping("/brief/regenerate")
    public ScopeBrief regenerateBrief(@PathVariable String id) {
        return briefService.regenerate(id);
    }

    @GetMapping("/export")
    public ResponseEntity<String> export(@PathVariable String id,
                                         @RequestParam(name = "format", defaultValue = "md") String format) {
        if (!"md".equalsIgnoreCase(format)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED",
                    "Only the md export format is supported.", Map.of("format", "Use format=md."));
        }
        String markdown = briefService.exportMarkdown(id);
        // The filename does not include the session id.
        String filename = "scopesignal-scope-brief.md";
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(TEXT_MARKDOWN);
        headers.setContentDisposition(ContentDisposition.attachment().filename(filename).build());
        headers.set(HttpHeaders.CACHE_CONTROL, "no-store");
        return new ResponseEntity<>(markdown, headers, HttpStatus.OK);
    }
}
