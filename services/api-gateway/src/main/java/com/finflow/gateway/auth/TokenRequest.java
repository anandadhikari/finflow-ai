package com.finflow.gateway.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record TokenRequest(

        @NotBlank(message = "username is required")
        @Size(max = 100)
        String username,

        @NotBlank(message = "password is required")
        @Size(max = 200)
        String password
) {
}
