package com.Alex.RiotTrackerApplication.collection;

import com.Alex.RiotTrackerApplication.rate.RiotRateLimiter;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RiotApiClientTest {

    private static final ParameterizedTypeReference<JsonNode> JSON = new ParameterizedTypeReference<>() {};

    private RiotApiClient clientFor(MockRiotServer server, int maxAttempts) {
        return new RiotApiClient(WebClient.builder(), new RiotRateLimiter(), "key", server.hostTemplate(), maxAttempts);
    }

    @Test
    void retriesAfterTooManyRequestsAndHonoursRetryAfter() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        try (MockRiotServer server = new MockRiotServer(path ->
                calls.incrementAndGet() == 1 ? MockRiotServer.Reply.tooMany("1") : MockRiotServer.Reply.ok("{\"a\":1}"))) {
            long start = System.currentTimeMillis();
            JsonNode body = clientFor(server, 3).get("eun1", "/x", JSON).block();
            long elapsed = System.currentTimeMillis() - start;
            assertEquals(1, body.get("a").asInt());
            assertEquals(2, calls.get());
            assertTrue(elapsed >= 900, "waited only " + elapsed);
        }
    }

    @Test
    void givesUpAfterMaxAttempts() throws Exception {
        try (MockRiotServer server = new MockRiotServer(path -> MockRiotServer.Reply.tooMany("0"))) {
            assertThrows(WebClientResponseException.TooManyRequests.class,
                    () -> clientFor(server, 2).get("eun1", "/x", JSON).block());
            assertEquals(2, server.requests().size());
        }
    }

    @Test
    void notFoundBecomesEmpty() throws Exception {
        try (MockRiotServer server = new MockRiotServer(path -> MockRiotServer.Reply.status(404))) {
            assertNull(clientFor(server, 3).getOrEmpty("eun1", "/x", JSON).block());
        }
    }

    @Test
    void clientErrorsAreNotRetried() throws Exception {
        try (MockRiotServer server = new MockRiotServer(path -> MockRiotServer.Reply.status(403))) {
            assertThrows(WebClientResponseException.Forbidden.class,
                    () -> clientFor(server, 5).get("eun1", "/x", JSON).block());
            assertEquals(1, server.requests().size());
        }
    }
}
