package com.finflow.ai.controller;

import com.finflow.ai.dto.InvestigationRequest;
import com.finflow.ai.dto.InvestigationResponse;
import com.finflow.ai.investigation.InvestigationService;
import com.finflow.ai.security.CurrentRole;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/ai/investigations")
@Tag(name = "AI investigations", description = "LLM-assisted exception investigation. Advisory only.")
public class InvestigationController {

    private final InvestigationService service;

    public InvestigationController(InvestigationService service) {
        this.service = service;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Investigate an exception",
            description = """
                    Loads verified facts, retrieves runbook excerpts and asks the local model for an explanation.
                    If the model is unavailable or its answer is not the expected JSON, the response is a
                    deterministic fallback (degraded=true) instead of an error. Every request is audited.""")
    public InvestigationResponse investigate(@Valid @RequestBody InvestigationRequest request,
                                             Authentication authentication) {
        return service.investigate(request, CurrentRole.of(authentication));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Read a stored investigation")
    public InvestigationResponse find(@PathVariable UUID id) {
        return service.find(id);
    }
}
