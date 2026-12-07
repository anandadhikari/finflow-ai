package com.finflow.security;

/**
 * The only roles in the platform (AGENTS.md §11). They travel in the token's {@code roles} claim and become
 * authorities with the {@code ROLE_} prefix, so URL rules use {@code hasAnyRole("OPERATOR", "ADMIN")}.
 */
public enum FinflowRoles {
    /** Operations staff: may inspect everything and resolve exceptions. */
    OPERATOR,
    /** Administrators: everything an operator can do plus knowledge-base changes. */
    ADMIN,
    /** Internal service-to-service calls, never a human. */
    SERVICE;

    public String authority() {
        return "ROLE_" + name();
    }
}
