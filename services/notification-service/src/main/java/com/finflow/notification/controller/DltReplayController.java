package com.finflow.notification.controller;

import com.finflow.notification.dto.DltReplayResponse;
import com.finflow.notification.dto.ReplayRequest;
import com.finflow.notification.service.DltReplayService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/dlt/reconciliation-events")
@Tag(name = "Dead-letter replay", description = "Authorized replay of reconciliation-events.DLT")
public class DltReplayController {

    private final DltReplayService service;

    public DltReplayController(DltReplayService service) {
        this.service = service;
    }

    @PostMapping("/replay")
    @Operation(summary = "Replay reconciliation-events.DLT back onto reconciliation-events",
            description = "ADMIN role required. Each replayed record is audited; consumers dedupe by event id.")
    public DltReplayResponse replay(@Valid @RequestBody(required = false) ReplayRequest request,
                                    Authentication authentication) {
        Integer maxRecords = request == null ? null : request.maxRecords();
        return service.replay(maxRecords, authentication.getName());
    }
}
