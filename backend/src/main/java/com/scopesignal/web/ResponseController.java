package com.scopesignal.web;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.scopesignal.service.ResponseService;
import com.scopesignal.web.dto.AnswerUpdateRequest;
import com.scopesignal.web.dto.ResponseInput;
import com.scopesignal.web.dto.ResponseList;

@RestController
@RequestMapping("/api/analyses/{id}")
public class ResponseController {

    private final ResponseService responseService;

    public ResponseController(ResponseService responseService) {
        this.responseService = responseService;
    }

    @PostMapping("/responses")
    public ResponseEntity<ResponseList> addResponse(
            @PathVariable String id, @RequestBody(required = false) ResponseInput request) {
        ResponseList body = new ResponseList(responseService.addResponse(
                id, request == null ? null : request.responseText(),
                request == null ? null : request.answers()));
        return ResponseEntity.status(HttpStatus.CREATED).body(body);
    }

    @PutMapping("/responses/{responseId}/answers/{answerId}")
    public ResponseList updateAnswer(
            @PathVariable String id,
            @PathVariable String responseId,
            @PathVariable String answerId,
            @RequestBody(required = false) AnswerUpdateRequest request) {
        return new ResponseList(responseService.updateAnswer(id, responseId, answerId, request));
    }
}
