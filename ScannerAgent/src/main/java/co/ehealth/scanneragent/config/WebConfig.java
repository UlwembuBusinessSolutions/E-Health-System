package co.ehealth.scanneragent.config;

import co.ehealth.scanneragent.ws.ScanWebSocketHandler;
import jakarta.servlet.Filter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;
import org.springframework.web.socket.server.standard.ServletServerContainerFactoryBean;

import java.util.ArrayList;
import java.util.List;

// The agent listens on 127.0.0.1 only (application.yml), and on top of that only
// the E-Health web app's own origins, plus the agent's own test page at
// http://127.0.0.1:<port>/, may open the scan socket or read /v1/health, so no
// other web page a user happens to visit can drive the scanner.
@Configuration
@EnableWebSocket
public class WebConfig implements WebMvcConfigurer, WebSocketConfigurer {

    // A finished four-finger capture carries four full-resolution PNGs plus the
    // whole-slap image, a few hundred KB of base64 in one message.
    private static final int MAX_MESSAGE_BYTES = 8 * 1024 * 1024;

    private final ScanWebSocketHandler scanHandler;
    private final List<String> origins;

    public WebConfig(AgentProperties props, ScanWebSocketHandler scanHandler, @Value("${server.port:8099}") int port) {
        this.scanHandler = scanHandler;
        this.origins = new ArrayList<>(props.allowedOrigins() == null ? List.of() : props.allowedOrigins());
        this.origins.add("http://127.0.0.1:" + port);
        this.origins.add("http://localhost:" + port);
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(scanHandler, "/v1/scan")
                .setAllowedOrigins(origins.toArray(String[]::new));
    }

    @Bean
    public ServletServerContainerFactoryBean webSocketContainer() {
        ServletServerContainerFactoryBean container = new ServletServerContainerFactoryBean();
        container.setMaxTextMessageBufferSize(MAX_MESSAGE_BYTES);
        return container;
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/v1/**")
                .allowedOrigins(origins.toArray(String[]::new))
                .allowedMethods("GET", "OPTIONS");
    }

    // Chrome/Edge "Private Network Access": an https:// page calling localhost
    // sends a preflight asking permission first. Granted only to allowed origins.
    @Bean
    public FilterRegistrationBean<Filter> privateNetworkAccessFilter() {
        Filter filter = (request, response, chain) -> {
            HttpServletRequest req = (HttpServletRequest) request;
            HttpServletResponse res = (HttpServletResponse) response;
            String origin = req.getHeader("Origin");
            if ("true".equalsIgnoreCase(req.getHeader("Access-Control-Request-Private-Network"))
                    && origin != null && origins.contains(origin)) {
                res.setHeader("Access-Control-Allow-Private-Network", "true");
            }
            chain.doFilter(request, response);
        };
        FilterRegistrationBean<Filter> bean = new FilterRegistrationBean<>(filter);
        bean.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return bean;
    }
}
