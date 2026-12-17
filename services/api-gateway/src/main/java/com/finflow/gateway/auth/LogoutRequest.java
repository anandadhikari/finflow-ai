package com.finflow.gateway.auth;

import jakarta.validation.constraints.Size;

/** Body of a logout call. The refresh token is optional: a client may hold only an access token. */
public record LogoutRequest(

        @Size(max = 4096)
        String refreshToken
) {
}
