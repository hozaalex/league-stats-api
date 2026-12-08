package com.Alex.RiotTrackerApplication.collection;

import com.Alex.RiotTrackerApplication.collection.model.CollectedPlayer;
import com.Alex.RiotTrackerApplication.collection.repository.CollectedPlayerRepository;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.logging.Logger;

@Component
public class PlayerSampler {

    static final String QUEUE_NAME = "RANKED_SOLO_5x5";
    static final List<String> APEX_TIERS = List.of("CHALLENGER", "GRANDMASTER", "MASTER");
    static final List<String> DIVISIONED_TIERS = List.of("DIAMOND", "EMERALD", "PLATINUM", "GOLD", "SILVER", "BRONZE", "IRON");
    static final List<String> DIVISIONS = List.of("I", "II", "III", "IV");
    private static final int MAX_PAGE = 512;

    private static final Logger log = Logger.getLogger(PlayerSampler.class.getName());
    private static final ParameterizedTypeReference<JsonNode> JSON = new ParameterizedTypeReference<>() {};
    private static final ParameterizedTypeReference<List<String>> STRINGS = new ParameterizedTypeReference<>() {};

    private final RiotApiClient client;
    private final CollectedPlayerRepository players;
    private final Pseudonymizer pseudonymizer;
    private final NameClassifier nameClassifier;
    private final String platform;
    private final String regional;
    private final int perTier;
    private final int activityDays;
    private final String seedsFile;
    private final Random random;

    public PlayerSampler(RiotApiClient client,
                         CollectedPlayerRepository players,
                         Pseudonymizer pseudonymizer,
                         NameClassifier nameClassifier,
                         @Value("${collection.platform:eun1}") String platform,
                         @Value("${collection.regional:europe}") String regional,
                         @Value("${collection.players-per-tier:30}") int perTier,
                         @Value("${collection.activity-days:30}") int activityDays,
                         @Value("${collection.seeds-file:}") String seedsFile,
                         @Value("${collection.random-seed:0}") long randomSeed) {
        this.client = client;
        this.players = players;
        this.pseudonymizer = pseudonymizer;
        this.nameClassifier = nameClassifier;
        this.platform = platform;
        this.regional = regional;
        this.perTier = perTier;
        this.activityDays = activityDays;
        this.seedsFile = seedsFile;
        this.random = randomSeed == 0 ? new Random() : new Random(randomSeed);
    }

    public void sampleAll() {
        for (String tier : APEX_TIERS) {
            int missing = perTier - (int) players.countByStratumAndSeedFalse(tier);
            if (missing > 0) {
                sampleApex(tier, missing);
            }
        }
        for (String tier : DIVISIONED_TIERS) {
            int missing = perTier - (int) players.countByStratumAndSeedFalse(tier);
            if (missing > 0) {
                sampleDivisioned(tier, missing);
            }
        }
    }

    public void loadSeeds() {
        if (seedsFile.isBlank()) {
            return;
        }
        List<String> lines;
        try {
            lines = Files.readAllLines(Path.of(seedsFile));
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read seeds file", e);
        }
        for (String line : lines) {
            String clean = nameClassifier.sanitize(line);
            int hash = clean.lastIndexOf('#');
            if (hash <= 0 || hash == clean.length() - 1) {
                continue;
            }
            addSeed(clean.substring(0, hash).trim(), clean.substring(hash + 1).trim());
        }
    }

    private void addSeed(String gameName, String tagLine) {
        JsonNode account = client.getOrEmpty(regional,
                "/riot/account/v1/accounts/by-riot-id/" + encode(gameName) + "/" + encode(tagLine), JSON).block();
        if (account == null || !account.hasNonNull("puuid")) {
            log.warning("Seed account not found");
            return;
        }
        String puuid = account.get("puuid").asText();
        if (players.existsById(puuid)) {
            return;
        }
        JsonNode entries = client.getOrEmpty(platform, "/lol/league/v4/entries/by-puuid/" + puuid, JSON).block();
        String stratum = "UNRANKED";
        String division = null;
        Integer rankedGames = null;
        if (entries != null) {
            for (JsonNode entry : entries) {
                if (QUEUE_NAME.equals(entry.path("queueType").asText())) {
                    stratum = entry.path("tier").asText("UNRANKED");
                    division = entry.path("rank").asText(null);
                    rankedGames = entry.path("wins").asInt() + entry.path("losses").asInt();
                }
            }
        }
        save(puuid, stratum, division, true, nameClassifier.isNormal(gameName), rankedGames);
    }

    private void sampleApex(String tier, int missing) {
        JsonNode league = client.getOrEmpty(platform,
                "/lol/league/v4/" + tier.toLowerCase(Locale.ROOT) + "leagues/by-queue/" + QUEUE_NAME, JSON).block();
        if (league == null) {
            return;
        }
        List<JsonNode> candidates = toList(league.path("entries"));
        pick(tier, null, candidates, missing);
    }

    private void sampleDivisioned(String tier, int missing) {
        int remaining = missing;
        for (int i = 0; i < DIVISIONS.size() && remaining > 0; i++) {
            int divisionsLeft = DIVISIONS.size() - i;
            int quota = (remaining + divisionsLeft - 1) / divisionsLeft;
            String division = DIVISIONS.get(i);
            int lastPage = lastPage(tier, division);
            if (lastPage == 0) {
                continue;
            }
            JsonNode page = client.getOrEmpty(platform, entriesPath(tier, division, 1 + random.nextInt(lastPage)), JSON).block();
            if (page == null) {
                continue;
            }
            remaining -= pick(tier, division, toList(page), quota);
        }
        if (remaining > 0) {
            log.warning("Stratum " + tier + " is short by " + remaining + " players");
        }
    }

    private int pick(String tier, String division, List<JsonNode> candidates, int quota) {
        Collections.shuffle(candidates, random);
        long since = Instant.now().minus(Duration.ofDays(activityDays)).getEpochSecond();
        int added = 0;
        for (JsonNode entry : candidates) {
            if (added >= quota) {
                break;
            }
            if (!entry.hasNonNull("puuid")) {
                throw new IllegalStateException("League entries do not contain puuid");
            }
            if (entry.path("inactive").asBoolean(false)) {
                continue;
            }
            String puuid = entry.get("puuid").asText();
            if (players.existsById(puuid) || !hasRecentMatch(puuid, since)) {
                continue;
            }
            save(puuid, tier, division, false, resolveNameNormal(puuid), gamesOf(entry));
            added++;
        }
        return added;
    }

    private boolean hasRecentMatch(String puuid, long sinceEpochSeconds) {
        List<String> ids = client.getOrEmpty(regional,
                "/lol/match/v5/matches/by-puuid/" + puuid + "/ids?start=0&count=1&startTime=" + sinceEpochSeconds, STRINGS).block();
        return ids != null && !ids.isEmpty();
    }

    private boolean resolveNameNormal(String puuid) {
        JsonNode account = client.getOrEmpty(regional, "/riot/account/v1/accounts/by-puuid/" + puuid, JSON).block();
        return account != null && nameClassifier.isNormal(account.path("gameName").asText(null));
    }

    private Integer gamesOf(JsonNode entry) {
        if (!entry.has("wins") || !entry.has("losses")) {
            return null;
        }
        return entry.get("wins").asInt() + entry.get("losses").asInt();
    }

    private void save(String puuid, String stratum, String division, boolean seed, boolean nameNormal, Integer rankedGames) {
        players.save(CollectedPlayer.builder()
                .puuid(puuid)
                .pseudonymId(pseudonymizer.pseudonymOf(puuid))
                .platform(platform)
                .stratum(stratum)
                .division(division)
                .seed(seed)
                .nameNormal(nameNormal)
                .rankedGames(rankedGames)
                .selectedAt(Instant.now())
                .build());
    }

    private int lastPage(String tier, String division) {
        if (!pageExists(tier, division, 1)) {
            return 0;
        }
        int low = 1;
        int high = 2;
        while (high <= MAX_PAGE && pageExists(tier, division, high)) {
            low = high;
            high *= 2;
        }
        while (high - low > 1) {
            int mid = (low + high) / 2;
            if (pageExists(tier, division, mid)) {
                low = mid;
            } else {
                high = mid;
            }
        }
        return low;
    }

    private boolean pageExists(String tier, String division, int page) {
        JsonNode body = client.getOrEmpty(platform, entriesPath(tier, division, page), JSON).block();
        return body != null && body.isArray() && !body.isEmpty();
    }

    private String entriesPath(String tier, String division, int page) {
        return "/lol/league/v4/entries/" + QUEUE_NAME + "/" + tier + "/" + division + "?page=" + page;
    }

    private List<JsonNode> toList(JsonNode array) {
        List<JsonNode> out = new ArrayList<>();
        array.forEach(out::add);
        return out;
    }

    private String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }
}
