package com.finflow.gateway;

import com.finflow.gateway.config.CorsProperties;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Guards the CORS origin list: a missing or wildcard origin must fail at startup instead of opening the API
 * to every site.
 */
class CorsPropertiesTest {

    @Test
    void trimsOriginsAndDropsBlankEntries() {
        CorsProperties properties = new CorsProperties(List.of(" http://localhost:5173 "));

        assertEquals(List.of("http://localhost:5173"), properties.allowedOrigins());
    }

    @Test
    void rejectsAnEmptyOriginList() {
        assertThrows(IllegalArgumentException.class, () -> new CorsProperties(List.of()));
        assertThrows(IllegalArgumentException.class, () -> new CorsProperties(List.of(" ")));
    }

    @Test
    void rejectsAWildcardOrigin() {
        assertThrows(IllegalArgumentException.class, () -> new CorsProperties(List.of("*")));
    }
}
