package com.finflow.gateway.auth;

import java.util.Set;

/**
 * @param expiresIn lifetime of the access token in seconds
 * @param refreshToken opaque to the caller; exchange it at {@code POST /api/v1/auth/refresh}
 */
public record TokenResponse(String accessToken,
                            String refreshToken,
                            String tokenType,
                            long expiresIn,
                            Set<String> roles) {
}
