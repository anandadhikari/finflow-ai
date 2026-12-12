package com.finflow.payment.controller;

import com.finflow.payment.dto.OutboxRequeueRequest;
import com.finflow.payment.dto.OutboxRequeueResponse;
import com.finflow.payment.service.OutboxRequeueService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/outbox/payments")
@Tag(name = "Outbox administration", description = "Authorized retry of terminal outbox rows")
public class OutboxRequeueController {

    private final OutboxRequeueService service;

    public OutboxRequeueController(OutboxRequeueService service) {
        this.service = service;
    }

    @PostMapping("/requeue")
    @Operation(summary = "Requeue terminal FAILED outbox events",
            description = "ADMIN role required. Each requested event is audited; non-FAILED rows are left alone.")
    public OutboxRequeueResponse requeue(@Valid @RequestBody OutboxRequeueRequest request,
                                         Authentication authentication) {
        return service.requeue(request.eventIds(), authentication.getName());
    }
}
