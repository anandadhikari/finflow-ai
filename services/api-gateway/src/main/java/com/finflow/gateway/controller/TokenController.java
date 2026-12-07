package com.finflow.gateway.controller;

import com.finflow.gateway.auth.TokenRequest;
import com.finflow.gateway.auth.TokenResponse;
import com.finflow.gateway.auth.TokenService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "Authentication", description = "Issues JWT access tokens")
public class TokenController {

    private final TokenService tokenService;

    public TokenController(TokenService tokenService) {
        this.tokenService = tokenService;
    }

    @PostMapping("/token")
    @Operation(summary = "Exchange credentials for an access token",
            description = "Returns a bearer token carrying the user's roles. Invalid credentials always get the "
                    + "same 401, so the endpoint cannot be used to discover usernames.")
    public TokenResponse token(@Valid @RequestBody TokenRequest request) {
        return tokenService.issue(request);
    }
}
