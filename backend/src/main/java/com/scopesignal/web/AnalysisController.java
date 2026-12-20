package com.scopesignal.web;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.scopesignal.model.ClarificationQuestion;
import com.scopesignal.model.CreatedAnalysis;
import com.scopesignal.model.Requirement;
import com.scopesignal.model.SessionView;
import com.scopesignal.service.AnalysisService;
import com.scopesignal.service.QuestionService;
import com.scopesignal.service.RequirementService;
import com.scopesignal.web.dto.CreateAnalysisRequest;
import com.scopesignal.web.dto.QuestionUpdateRequest;
import com.scopesignal.web.dto.RequirementReviewRequest;
import com.scopesignal.web.dto.RequirementUpdateRequest;

@RestController
@RequestMapping("/api/analyses")
public class AnalysisController {

    private final AnalysisService service;
    private final QuestionService questionService;
    private final RequirementService requirementService;

    public AnalysisController(
            AnalysisService service, QuestionService questionService, RequirementService requirementService) {
        this.service = service;
        this.questionService = questionService;
        this.requirementService = requirementService;
    }

    @PostMapping
    public ResponseEntity<CreatedAnalysis> create(@RequestBody(required = false) CreateAnalysisRequest request) {
        String text = request == null ? null : request.requestText();
        return ResponseEntity.status(HttpStatus.CREATED).body(service.analyze(text));
    }

    @GetMapping("/{id}")
    public SessionView get(@PathVariable String id) {
        return service.get(id);
    }

    @PutMapping("/{id}/requirements/{requirementId}")
    public Requirement updateRequirement(
            @PathVariable String id,
            @PathVariable String requirementId,
            @RequestBody(required = false) RequirementUpdateRequest request) {
        return requirementService.update(id, requirementId, request);
    }

    @PostMapping("/{id}/requirements/{requirementId}/review")
    public Requirement reviewRequirement(
            @PathVariable String id,
            @PathVariable String requirementId,
            @RequestBody(required = false) RequirementReviewRequest request) {
        return requirementService.review(id, requirementId, request == null ? null : request.decision());
    }

    @PutMapping("/{id}/questions")
    public List<ClarificationQuestion> updateQuestions(
            @PathVariable String id, @RequestBody(required = false) QuestionUpdateRequest request) {
        return questionService.replaceQuestions(id, request == null ? null : request.questions());
    }

    @PostMapping("/{id}/questions/accept-unreviewed")
    public List<ClarificationQuestion> approveAllQuestions(@PathVariable String id) {
        return questionService.approveAll(id);
    }
}
