package com.finflow.gateway.auth;

import com.finflow.security.SecurityErrorWriter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Rejects an access token whose id has been revoked (logout, or a rotated refresh token's old access token).
 *
 * <p>Runs after the security filter chain, so the JWT is already verified, and before the rate limiter. Auth
 * endpoints are skipped, because a client with a revoked access token must still be able to refresh or retry
 * logout. Backend services stay stateless; short access-token lifetime and this gateway check bound a revoked
 * token's use (ADR 0030).
 */
@Component
@Order(Ordered.LOWEST_PRECEDENCE - 1)
public class RevokedTokenFilter extends OncePerRequestFilter {

    private final RevocationStore revocationStore;

    public RevokedTokenFilter(RevocationStore revocationStore) {
        this.revocationStore = revocationStore;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        if (request.getRequestURI().startsWith("/api/v1/auth/")) {
            chain.doFilter(request, response);
            return;
        }
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication instanceof JwtAuthenticationToken jwtAuthentication) {
            String tokenId = jwtAuthentication.getToken().getId();
            if (tokenId != null && revocationStore.isRevoked(tokenId)) {
                SecurityErrorWriter.unauthorized(response, request.getRequestURI());
                return;
            }
        }
        chain.doFilter(request, response);
    }
}
