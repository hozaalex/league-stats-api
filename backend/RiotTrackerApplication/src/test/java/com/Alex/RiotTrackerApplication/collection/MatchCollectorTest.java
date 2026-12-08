package com.Alex.RiotTrackerApplication.collection;

import com.Alex.RiotTrackerApplication.collection.model.CollectedMatch;
import com.Alex.RiotTrackerApplication.collection.model.CollectedPlayer;
import com.Alex.RiotTrackerApplication.collection.model.CollectedPlayerMatch;
import com.Alex.RiotTrackerApplication.collection.repository.CollectedMatchRepository;
import com.Alex.RiotTrackerApplication.collection.repository.CollectedPlayerMatchRepository;
import com.Alex.RiotTrackerApplication.collection.repository.CollectedPlayerRepository;
import com.Alex.RiotTrackerApplication.rate.RiotRateLimiter;
import org.junit.jupiter.api.Test;
import org.springframework.web.reactive.function.client.WebClient;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MatchCollectorTest {

    private static String matchJson(long start) {
        return "{\"info\":{\"platformId\":\"EUN1\",\"queueId\":420,\"gameVersion\":\"15.1\","
                + "\"gameStartTimestamp\":" + start + ",\"gameEndTimestamp\":" + (start + 1800000)
                + ",\"gameDuration\":1800}}";
    }

    @Test
    void storesMatchesOncePerMatchAndLinksEachPlayer() throws Exception {
        try (MockRiotServer server = new MockRiotServer(path -> {
            if (path.contains("/ids")) {
                return MockRiotServer.Reply.ok("[\"EUN1_1\",\"EUN1_2\"]");
            }
            if (path.endsWith("EUN1_1")) {
                return MockRiotServer.Reply.ok(matchJson(1000));
            }
            return MockRiotServer.Reply.ok(matchJson(2000));
        })) {
            CollectedPlayerRepository players = mock(CollectedPlayerRepository.class);
            CollectedMatchRepository matches = mock(CollectedMatchRepository.class);
            CollectedPlayerMatchRepository links = mock(CollectedPlayerMatchRepository.class);
            Set<String> storedMatches = new HashSet<>();
            Set<String> storedLinks = new HashSet<>();
            when(matches.existsById(anyString())).thenAnswer(i -> storedMatches.contains(i.<String>getArgument(0)));
            when(matches.save(any(CollectedMatch.class))).thenAnswer(i -> {
                storedMatches.add(i.<CollectedMatch>getArgument(0).getMatchId());
                return i.getArgument(0);
            });
            when(links.existsByPuuidAndMatchId(anyString(), anyString()))
                    .thenAnswer(i -> storedLinks.contains(i.getArgument(0) + "|" + i.getArgument(1)));
            when(links.save(any(CollectedPlayerMatch.class))).thenAnswer(i -> {
                CollectedPlayerMatch link = i.getArgument(0);
                storedLinks.add(link.getPuuid() + "|" + link.getMatchId());
                return link;
            });
            RiotApiClient client = new RiotApiClient(WebClient.builder(), new RiotRateLimiter(), "key", server.hostTemplate(), 3);
            MatchCollector collector = new MatchCollector(client, players, matches, links, "europe", 12, 400);
            CollectedPlayer first = CollectedPlayer.builder().puuid("p1").pseudonymId("a").build();
            CollectedPlayer second = CollectedPlayer.builder().puuid("p2").pseudonymId("b").build();
            when(players.findByCompletedAtIsNull()).thenReturn(List.of(first, second));

            collector.collectAll();

            assertEquals(Set.of("EUN1_1", "EUN1_2"), storedMatches);
            assertEquals(4, storedLinks.size());
            assertNotNull(first.getCompletedAt());
            assertNotNull(second.getCompletedAt());
            assertEquals(2, first.getMatchCount());
            assertFalse(first.isTruncated());
            long detailCalls = server.requests().stream().filter(r -> r.contains("/matches/EUN1_")).count();
            assertEquals(2, detailCalls);
            assertTrue(server.requests().stream().anyMatch(r -> r.contains("count=100") && r.contains("startTime=")));
        }
    }

    @Test
    void marksPlayerAsTruncatedWhenCapIsReached() throws Exception {
        try (MockRiotServer server = new MockRiotServer(path -> {
            if (path.contains("/ids")) {
                int start = Integer.parseInt(path.replaceAll(".*[?&]start=(\\d+).*", "$1"));
                List<String> ids = new java.util.ArrayList<>();
                for (int i = 0; i < 100; i++) {
                    ids.add("\"EUN1_" + (start + i) + "\"");
                }
                return MockRiotServer.Reply.ok("[" + String.join(",", ids) + "]");
            }
            return MockRiotServer.Reply.ok(matchJson(1000));
        })) {
            CollectedPlayerRepository players = mock(CollectedPlayerRepository.class);
            CollectedMatchRepository matches = mock(CollectedMatchRepository.class);
            CollectedPlayerMatchRepository links = mock(CollectedPlayerMatchRepository.class);
            RiotApiClient client = new RiotApiClient(WebClient.builder(), new RiotRateLimiter(), "key", server.hostTemplate(), 3);
            MatchCollector collector = new MatchCollector(client, players, matches, links, "europe", 12, 200);
            CollectedPlayer player = CollectedPlayer.builder().puuid("p1").pseudonymId("a").build();

            collector.collect(player);

            assertEquals(200, player.getMatchCount());
            assertTrue(player.isTruncated());
        }
    }
}
