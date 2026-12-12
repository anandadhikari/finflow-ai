package com.finflow.ai.security;

import org.springframework.security.core.Authentication;

/**
 * The single retrieval role for a caller. ADMIN wins when both authorities are present; the AI endpoints accept
 * only OPERATOR and ADMIN (see SecurityConfig), so there is no third case to map.
 */
public final class CurrentRole {

    public static final String OPERATOR = "OPERATOR";
    public static final String ADMIN = "ADMIN";

    private CurrentRole() {
    }

    public static String of(Authentication authentication) {
        boolean admin = authentication.getAuthorities().stream()
                .anyMatch(authority -> "ROLE_ADMIN".equals(authority.getAuthority()));
        return admin ? ADMIN : OPERATOR;
    }
}
