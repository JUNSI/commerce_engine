package com.deepcommerce.common.web.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;

import java.util.Arrays;
import java.util.List;

/**
 * Explicit-origin CORS policy. Wildcard origins with credentials are never allowed.
 * Configure additional origins with {@code ce.cors.allowed-origins} (comma separated).
 */
@Configuration
public class CorsConfig {

    @Value("${ce.cors.allowed-origins:http://localhost:5173,http://localhost:4173,http://127.0.0.1:5173,http://127.0.0.1:4173}")
    private String allowedOrigins;

    @Bean
    public CorsFilter corsFilter() {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowCredentials(true);
        List<String> origins = Arrays.stream(allowedOrigins.split(","))
            .map(String::trim)
            .filter(origin -> !origin.isEmpty() && !"*".equals(origin))
            .toList();
        config.setAllowedOrigins(origins);
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of(
            "Authorization", "Content-Type", "Accept", "Idempotency-Key", "X-Request-Id",
            "X-Correlation-Id", "traceparent", "X-Trace-Id", "X-Channel", "X-Store-Code",
            "X-CE-Tenant-Id", "X-CE-Maison-Id", "X-CE-Market-Id", "X-CE-Selling-Entity-Id",
            "X-CE-Customer-Id", "X-CE-Session-Id", "X-CE-Workspace-Id", "X-CE-Release-Id"));
        config.setExposedHeaders(List.of("traceparent", "X-Trace-Id", "X-Request-Id"));
        config.setMaxAge(3600L);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return new CorsFilter(source);
    }
}
