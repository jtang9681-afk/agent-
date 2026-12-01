package com.heartharbor.agent.security;

import com.heartharbor.agent.config.HeartHarborProperties;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

/** Protects MCP transport endpoints with a server-owned credential independent from user auth. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class McpInternalAuthenticationFilter implements WebFilter {
    public static final String HEADER = "X-HeartHarbor-Internal-Token";
    private final HeartHarborProperties properties;

    public McpInternalAuthenticationFilter(HeartHarborProperties properties) {
        this.properties = properties;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        String path = exchange.getRequest().getPath().value();
        String ssePath = properties.getMcp().getSseEndpoint();
        String messagePath = properties.getMcp().getMessageEndpoint();
        if (!path.equals(ssePath) && !path.equals(messagePath)) return chain.filter(exchange);

        String expected = properties.getMcp().getInternalToken();
        String supplied = exchange.getRequest().getHeaders().getFirst(HEADER);
        boolean valid = !expected.isBlank() && supplied != null && MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8), supplied.getBytes(StandardCharsets.UTF_8));
        if (valid) return chain.filter(exchange);
        exchange.getResponse().setStatusCode(HttpStatus.UNAUTHORIZED);
        return exchange.getResponse().setComplete();
    }
}
