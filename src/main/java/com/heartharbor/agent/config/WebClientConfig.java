package com.heartharbor.agent.config;

import java.net.URI;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.ExchangeFilterFunction;

@Configuration
/**
 * 共享 WebClient.Builder。
 *
 * <p>模型服务、embedding 服务和 HTTP MCP 工具都复用这个 Builder，便于统一扩展超时、
 * 日志或代理设置。</p>
 */
public class WebClientConfig {

    @Bean
    public WebClient.Builder webClientBuilder(HeartHarborProperties properties) {
        String token = properties.getMcp().getInternalToken();
        URI server = URI.create(properties.getMcp().getServerUrl());
        String ssePath = properties.getMcp().getSseEndpoint();
        String messagePath = properties.getMcp().getMessageEndpoint();
        ExchangeFilterFunction mcpInternalAuthentication = (request, next) -> {
            URI target = request.url();
            boolean sameOrigin = java.util.Objects.equals(server.getScheme(), target.getScheme())
                    && java.util.Objects.equals(server.getHost(), target.getHost())
                    && effectivePort(server) == effectivePort(target);
            boolean mcpEndpoint = target.getPath().equals(ssePath) || target.getPath().equals(messagePath);
            if (!token.isBlank() && sameOrigin && mcpEndpoint) {
                return next.exchange(org.springframework.web.reactive.function.client.ClientRequest.from(request)
                        .header("X-HeartHarbor-Internal-Token", token).build());
            }
            return next.exchange(request);
        };
        return WebClient.builder().filter(mcpInternalAuthentication);
    }

    private int effectivePort(URI uri) {
        if (uri.getPort() >= 0) return uri.getPort();
        return "https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80;
    }
}
