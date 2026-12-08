package com.Alex.RiotTrackerApplication.collection;

import com.Alex.RiotTrackerApplication.rate.RiotRateLimiter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.time.Duration;

@Component
public class RiotApiClient {

    private final WebClient webClient;
    private final RiotRateLimiter rateLimiter;
    private final String apiKey;
    private final String hostTemplate;
    private final int maxAttempts;

    public RiotApiClient(WebClient.Builder webClientBuilder,
                         RiotRateLimiter rateLimiter,
                         @Value("${riot.api.key}") String apiKey,
                         @Value("${riot.api.host-template:https://%s.api.riotgames.com}") String hostTemplate,
                         @Value("${riot.api.max-attempts:6}") int maxAttempts) {
        this.webClient = webClientBuilder.build();
        this.rateLimiter = rateLimiter;
        this.apiKey = apiKey;
        this.hostTemplate = hostTemplate;
        this.maxAttempts = maxAttempts;
    }

    public <T> Mono<T> get(String routing, String path, ParameterizedTypeReference<T> type) {
        return attempt(String.format(hostTemplate, routing) + path, type, 1);
    }

    public <T> Mono<T> getOrEmpty(String routing, String path, ParameterizedTypeReference<T> type) {
        return get(routing, path, type)
                .onErrorResume(WebClientResponseException.NotFound.class, e -> Mono.empty());
    }

    private <T> Mono<T> attempt(String url, ParameterizedTypeReference<T> type, int attempt) {
        return rateLimiter.acquirePermission()
                .then(Mono.defer(() -> webClient.get()
                        .uri(URI.create(url))
                        .header("X-Riot-Token", apiKey)
                        .retrieve()
                        .bodyToMono(type)))
                .onErrorResume(WebClientResponseException.class, e -> {
                    if (attempt >= maxAttempts) {
                        return Mono.error(e);
                    }
                    if (e.getStatusCode().value() == HttpStatus.TOO_MANY_REQUESTS.value()) {
                        rateLimiter.penalize(retryAfter(e));
                        return attempt(url, type, attempt + 1);
                    }
                    if (e.getStatusCode().is5xxServerError()) {
                        return Mono.delay(Duration.ofSeconds(1L << Math.min(attempt, 5)))
                                .then(Mono.defer(() -> attempt(url, type, attempt + 1)));
                    }
                    return Mono.error(e);
                });
    }

    private Duration retryAfter(WebClientResponseException e) {
        String header = e.getHeaders().getFirst("Retry-After");
        if (header != null) {
            try {
                return Duration.ofSeconds(Long.parseLong(header.trim()));
            } catch (NumberFormatException ignored) {
            }
        }
        return Duration.ofSeconds(10);
    }
}
