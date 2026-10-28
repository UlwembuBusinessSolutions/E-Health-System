package com.company.fingerprint.agent.config;

import com.company.fingerprint.agent.ws.ScanWebSocketHandler;
import jakarta.servlet.Filter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

/**
 * Security for the agent: only the web app's own address may talk to the scanner.
 * Any other website open in the browser is rejected (HTTP 403).
 */
@Configuration
@EnableWebSocket
public class WebConfig implements WebMvcConfigurer, WebSocketConfigurer {

    private final AgentProperties props;
    private final ScanWebSocketHandler scanHandler;

    public WebConfig(AgentProperties props, ScanWebSocketHandler scanHandler) {
        this.props = props;
        this.scanHandler = scanHandler;
    }

    /** WebSocket: ws://localhost:8099/v1/scan — the Origin header is checked during the handshake. */
    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(scanHandler, "/v1/scan")
                .setAllowedOrigins(props.allowedOrigins().toArray(String[]::new));
    }

    /** HTTP: CORS for the health endpoint. */
    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/v1/**")
                .allowedOrigins(props.allowedOrigins().toArray(String[]::new))
                .allowedMethods("GET", "OPTIONS");
    }

    /**
     * Chrome's Local Network Access / Private Network Access preflight:
     * when a page served from the server calls localhost, Chrome may send
     * "Access-Control-Request-Private-Network: true" and expects this answer.
     */
    @Bean
    public FilterRegistrationBean<Filter> privateNetworkAccessFilter() {
        Filter filter = (request, response, chain) -> {
            HttpServletRequest req = (HttpServletRequest) request;
            HttpServletResponse res = (HttpServletResponse) response;
            String origin = req.getHeader("Origin");
            if ("true".equalsIgnoreCase(req.getHeader("Access-Control-Request-Private-Network"))
                    && origin != null && props.allowedOrigins().contains(origin)) {
                res.setHeader("Access-Control-Allow-Private-Network", "true");
            }
            chain.doFilter(request, response);
        };
        FilterRegistrationBean<Filter> bean = new FilterRegistrationBean<>(filter);
        bean.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return bean;
    }
}
