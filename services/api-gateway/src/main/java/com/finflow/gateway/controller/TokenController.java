package com.finflow.gateway.controller;

import com.finflow.gateway.auth.LogoutRequest;
import com.finflow.gateway.auth.RefreshRequest;
import com.finflow.gateway.auth.TokenRequest;
import com.finflow.gateway.auth.TokenResponse;
import com.finflow.gateway.auth.TokenService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "Authentication", description = "Issues, refreshes and revokes JWT tokens")
public class TokenController {

    private final TokenService tokenService;

    public TokenController(TokenService tokenService) {
        this.tokenService = tokenService;
    }

    @PostMapping("/token")
    @Operation(summary = "Exchange credentials for an access token and a refresh token",
            description = "Returns a bearer access token carrying the user's roles and a refresh token. Invalid "
                    + "credentials always get the same 401, so the endpoint cannot be used to discover usernames.")
    public TokenResponse token(@Valid @RequestBody TokenRequest request) {
        return tokenService.issue(request);
    }

    @PostMapping("/refresh")
    @Operation(summary = "Exchange a refresh token for a new token pair",
            description = "The presented refresh token is revoked on success, so it works once. An unknown, "
                    + "expired or already used refresh token gets 401.")
    public TokenResponse refresh(@Valid @RequestBody RefreshRequest request) {
        return tokenService.refresh(request);
    }

    @PostMapping("/logout")
    @Operation(summary = "Revoke the presented access and refresh tokens",
            description = "Revokes the bearer access token, when the Authorization header holds a valid one, and "
                    + "the refresh token in the body, when present. Returns 204 even if a token is already expired "
                    + "or unknown. A revoked access token is rejected at the gateway until it expires.")
    public ResponseEntity<Void> logout(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @Valid @RequestBody(required = false) LogoutRequest request) {
        tokenService.logout(authorization, request);
        return ResponseEntity.noContent().build();
    }
}
