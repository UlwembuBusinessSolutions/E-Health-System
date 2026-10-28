package com.company.fingerprint.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * CORS is only needed when the React app is served from a different address than the backend
 * (e.g. the Vite dev server on localhost:5173). In production, serve React from the same
 * server and leave cors-allowed-origins empty.
 */
@Configuration
public class WebConfig implements WebMvcConfigurer {

    private final FingerprintProperties props;

    public WebConfig(FingerprintProperties props) {
        this.props = props;
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        if (props.corsAllowedOrigins() == null || props.corsAllowedOrigins().isEmpty()) return;
        registry.addMapping("/api/**")
                .allowedOrigins(props.corsAllowedOrigins().toArray(String[]::new))
                .allowedMethods("GET", "POST", "DELETE", "OPTIONS")
                .allowedHeaders("Content-Type", "Authorization")
                .allowCredentials(true);
    }
}
