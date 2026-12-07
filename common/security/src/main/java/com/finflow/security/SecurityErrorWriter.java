package com.finflow.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Writes the same error body as the controller advice for authentication and authorization failures, which happen
 * in the filter chain before any controller is reached.
 */
public final class SecurityErrorWriter {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private SecurityErrorWriter() {
    }

    public static void unauthorized(HttpServletResponse response, String path) throws IOException {
        write(response, 401, "Unauthorized", "Authentication is required", path);
    }

    public static void forbidden(HttpServletResponse response, String path) throws IOException {
        write(response, 403, "Forbidden", "Access is denied", path);
    }

    private static void write(HttpServletResponse response, int status, String error, String message, String path)
            throws IOException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("timestamp", Instant.now().toString());
        body.put("status", status);
        body.put("error", error);
        body.put("message", message);
        body.put("path", path);
        body.put("fieldErrors", List.of());

        response.setStatus(status);
        response.setContentType("application/json");
        response.setCharacterEncoding("UTF-8");
        MAPPER.writeValue(response.getWriter(), body);
    }
}
