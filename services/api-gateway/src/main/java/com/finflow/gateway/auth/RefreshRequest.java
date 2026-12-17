package com.finflow.gateway.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RefreshRequest(

        @NotBlank(message = "refreshToken is required")
        @Size(max = 4096)
        String refreshToken
) {
}
