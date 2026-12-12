package com.finflow.transaction.controller;

import com.finflow.transaction.dto.DltReplayResponse;
import com.finflow.transaction.dto.ReplayRequest;
import com.finflow.transaction.service.DltReplayService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/dlt/payment-events")
@Tag(name = "Dead-letter replay", description = "Authorized replay of payment-events.DLT")
public class DltReplayController {

    private final DltReplayService service;

    public DltReplayController(DltReplayService service) {
        this.service = service;
    }

    @PostMapping("/replay")
    @Operation(summary = "Replay payment-events.DLT back onto payment-events",
            description = "ADMIN role required. Each replayed record is audited; consumers dedupe by event id.")
    public DltReplayResponse replay(@Valid @RequestBody(required = false) ReplayRequest request,
                                    Authentication authentication) {
        Integer maxRecords = request == null ? null : request.maxRecords();
        return service.replay(maxRecords, authentication.getName());
    }
}
