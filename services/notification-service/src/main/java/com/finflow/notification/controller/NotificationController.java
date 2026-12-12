package com.finflow.notification.controller;

import com.finflow.notification.dto.NotificationResponse;
import com.finflow.notification.dto.PageResponse;
import com.finflow.notification.entity.NotificationStatus;
import com.finflow.notification.exception.NotificationNotFoundException;
import com.finflow.notification.repository.NotificationRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/notifications")
@Validated
@Tag(name = "Notifications", description = "Reconciliation alerts delivered by the notification service")
public class NotificationController {

    private final NotificationRepository notifications;

    public NotificationController(NotificationRepository notifications) {
        this.notifications = notifications;
    }

    @GetMapping
    @Operation(summary = "List notifications",
            description = "Newest first, optionally filtered by delivery status.")
    public PageResponse<NotificationResponse> list(
            @RequestParam(required = false) NotificationStatus status,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {

        Specification<com.finflow.notification.entity.NotificationEntity> specification =
                (root, query, builder) -> status == null
                        ? builder.conjunction()
                        : builder.equal(root.get("status"), status);
        var result = notifications.findAll(specification,
                PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt")));
        return PageResponse.from(result, NotificationResponse::from);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get one notification")
    public NotificationResponse get(@PathVariable UUID id) {
        return notifications.findById(id)
                .map(NotificationResponse::from)
                .orElseThrow(() -> new NotificationNotFoundException(id));
    }
}
