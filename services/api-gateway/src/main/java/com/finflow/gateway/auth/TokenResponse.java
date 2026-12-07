package com.finflow.gateway.auth;

import java.util.Set;

/** @param expiresIn lifetime of the token in seconds */
public record TokenResponse(String accessToken, String tokenType, long expiresIn, Set<String> roles) {
}
