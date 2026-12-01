package com.heartharbor.agent.harness;

import static org.assertj.core.api.Assertions.assertThat;

import com.heartharbor.agent.config.HeartHarborProperties;
import com.heartharbor.agent.security.McpInternalAuthenticationFilter;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.WebFilterChain;

class McpInternalAuthenticationFilterTests {
    @Test
    void rejectsMcpTransportWhenInternalCredentialIsMissing() {
        HeartHarborProperties properties = new HeartHarborProperties();
        properties.getMcp().setInternalToken("test-internal-secret");
        McpInternalAuthenticationFilter filter = new McpInternalAuthenticationFilter(properties);
        MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/sse"));
        AtomicBoolean chainCalled = new AtomicBoolean();
        WebFilterChain chain = request -> {
            chainCalled.set(true);
            return reactor.core.publisher.Mono.empty();
        };

        filter.filter(exchange, chain).block();

        assertThat(chainCalled).isFalse();
        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void acceptsMcpTransportOnlyWithMatchingInternalCredential() {
        HeartHarborProperties properties = new HeartHarborProperties();
        properties.getMcp().setInternalToken("test-internal-secret");
        McpInternalAuthenticationFilter filter = new McpInternalAuthenticationFilter(properties);
        MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/sse")
                .header(McpInternalAuthenticationFilter.HEADER, "test-internal-secret"));
        AtomicBoolean chainCalled = new AtomicBoolean();
        WebFilterChain chain = request -> {
            chainCalled.set(true);
            return request.getResponse().setComplete();
        };

        filter.filter(exchange, chain).block();

        assertThat(chainCalled).isTrue();
        assertThat(exchange.getResponse().getStatusCode()).isNull();
    }

    @Test
    void failsClosedWhenServerCredentialIsNotConfigured() {
        HeartHarborProperties properties = new HeartHarborProperties();
        McpInternalAuthenticationFilter filter = new McpInternalAuthenticationFilter(properties);
        MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.post("/mcp/messages"));

        filter.filter(exchange, request -> request.getResponse().setComplete()).block();

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }
}
