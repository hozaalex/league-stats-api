package com.Alex.RiotTrackerApplication.collection;

import com.Alex.RiotTrackerApplication.collection.model.CollectedPlayer;
import com.Alex.RiotTrackerApplication.collection.repository.CollectedPlayerRepository;
import com.Alex.RiotTrackerApplication.rate.RiotRateLimiter;
import org.junit.jupiter.api.Test;
import org.springframework.web.reactive.function.client.WebClient;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PlayerSamplerTest {

    private static final Pattern ENTRIES = Pattern.compile("/entries/RANKED_SOLO_5x5/([A-Z]+)/([IV]+)\\?page=(\\d+)");
    private static final Pattern APEX = Pattern.compile("/lol/league/v4/([a-z]+)leagues/");

    private static String entry(String puuid, boolean inactive) {
        return "{\"puuid\":\"" + puuid + "\",\"inactive\":" + inactive + "}";
    }

    private static MockRiotServer.Reply route(String path) {
        Matcher apex = APEX.matcher(path);
        if (apex.find()) {
            List<String> entries = new ArrayList<>();
            for (int i = 0; i < 20; i++) {
                entries.add(entry("apex-" + apex.group(1) + "-" + i, i == 0));
            }
            return MockRiotServer.Reply.ok("{\"entries\":[" + String.join(",", entries) + "]}");
        }
        Matcher page = ENTRIES.matcher(path);
        if (page.find()) {
            int number = Integer.parseInt(page.group(3));
            if (number > 3) {
                return MockRiotServer.Reply.ok("[]");
            }
            List<String> entries = new ArrayList<>();
            for (int i = 0; i < 15; i++) {
                entries.add(entry(page.group(1) + "-" + page.group(2) + "-" + number + "-" + i, false));
            }
            return MockRiotServer.Reply.ok("[" + String.join(",", entries) + "]");
        }
        if (path.contains("/ids")) {
            return MockRiotServer.Reply.ok("[\"EUN1_1\"]");
        }
        if (path.contains("/accounts/by-puuid/")) {
            return MockRiotServer.Reply.ok("{\"gameName\":\"Normal Name\"}");
        }
        return MockRiotServer.Reply.status(404);
    }

    @Test
    void samplesEqualCountsFromEveryTierAndSkipsInactive() throws Exception {
        try (MockRiotServer server = new MockRiotServer(PlayerSamplerTest::route)) {
            CollectedPlayerRepository repository = mock(CollectedPlayerRepository.class);
            Map<String, CollectedPlayer> stored = new java.util.concurrent.ConcurrentHashMap<>();
            when(repository.existsById(anyString())).thenAnswer(i -> stored.containsKey(i.<String>getArgument(0)));
            when(repository.countByStratumAndSeedFalse(anyString())).thenAnswer(i -> stored.values().stream()
                    .filter(p -> !p.isSeed() && p.getStratum().equals(i.getArgument(0))).count());
            when(repository.save(any(CollectedPlayer.class))).thenAnswer(i -> {
                CollectedPlayer player = i.getArgument(0);
                stored.put(player.getPuuid(), player);
                return player;
            });
            RiotApiClient client = new RiotApiClient(WebClient.builder(), new RiotRateLimiter(), "key", server.hostTemplate(), 3);
            PlayerSampler sampler = new PlayerSampler(client, repository, new Pseudonymizer("salt"), new NameClassifier(),
                    "eun1", "europe", 6, 30, 420, "", 42);

            sampler.sampleAll();

            Map<String, Long> perStratum = stored.values().stream()
                    .collect(Collectors.groupingBy(CollectedPlayer::getStratum, Collectors.counting()));
            assertEquals(10, perStratum.size());
            perStratum.values().forEach(count -> assertEquals(6L, count));
            assertTrue(stored.values().stream().noneMatch(p -> p.getPuuid().endsWith("-0") && p.getPuuid().startsWith("apex")));
            assertTrue(stored.values().stream().allMatch(CollectedPlayer::isNameNormal));
            assertEquals(stored.size(), stored.values().stream().map(CollectedPlayer::getPseudonymId).distinct().count());
        }
    }

    @Test
    void classifiesNames() {
        NameClassifier classifier = new NameClassifier();
        assertTrue(classifier.isNormal("Nachosboy26"));
        assertTrue(classifier.isNormal("Mihai Pop"));
        assertTrue(!classifier.isNormal("⁨centaur⁩"));
        assertTrue(!classifier.isNormal("x"));
        assertEquals("centaur an pat", classifier.sanitize("⁦centaur an pat⁩"));
    }
}
