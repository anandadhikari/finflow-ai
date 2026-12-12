package com.finflow.reconciliation.controller;

import com.finflow.reconciliation.service.InternalTransactionProjectionRebuildService;
import com.finflow.reconciliation.service.InternalTransactionProjectionRebuildService.RebuildResult;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/admin/projection")
public class ProjectionRebuildController {

    private final InternalTransactionProjectionRebuildService rebuildService;

    public ProjectionRebuildController(InternalTransactionProjectionRebuildService rebuildService) {
        this.rebuildService = rebuildService;
    }

    @PostMapping("/rebuild")
    public ResponseEntity<Map<String, Object>> rebuild(Authentication authentication) {
        RebuildResult result = rebuildService.rebuild(authentication.getName());

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("rebuildId", result.rebuildId());
        body.put("eventsApplied", result.eventsApplied());
        body.put("failedEvents", result.failedEvents());
        body.put("status", result.status().name());
        return ResponseEntity.ok(body);
    }
}
