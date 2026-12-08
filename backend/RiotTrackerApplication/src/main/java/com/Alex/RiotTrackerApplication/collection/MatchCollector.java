package com.Alex.RiotTrackerApplication.collection;

import com.Alex.RiotTrackerApplication.collection.model.CollectedMatch;
import com.Alex.RiotTrackerApplication.collection.model.CollectedPlayer;
import com.Alex.RiotTrackerApplication.collection.model.CollectedPlayerMatch;
import com.Alex.RiotTrackerApplication.collection.repository.CollectedMatchRepository;
import com.Alex.RiotTrackerApplication.collection.repository.CollectedPlayerMatchRepository;
import com.Alex.RiotTrackerApplication.collection.repository.CollectedPlayerRepository;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.logging.Logger;

@Component
public class MatchCollector {

    private static final int PAGE_SIZE = 100;
    private static final Logger log = Logger.getLogger(MatchCollector.class.getName());
    private static final ParameterizedTypeReference<JsonNode> JSON = new ParameterizedTypeReference<>() {};
    private static final ParameterizedTypeReference<List<String>> STRINGS = new ParameterizedTypeReference<>() {};

    private final RiotApiClient client;
    private final CollectedPlayerRepository players;
    private final CollectedMatchRepository matches;
    private final CollectedPlayerMatchRepository links;
    private final String regional;
    private final int windowWeeks;
    private final int maxMatchesPerPlayer;

    public MatchCollector(RiotApiClient client,
                          CollectedPlayerRepository players,
                          CollectedMatchRepository matches,
                          CollectedPlayerMatchRepository links,
                          @Value("${collection.regional:europe}") String regional,
                          @Value("${collection.window-weeks:12}") int windowWeeks,
                          @Value("${collection.max-matches-per-player:400}") int maxMatchesPerPlayer) {
        this.client = client;
        this.players = players;
        this.matches = matches;
        this.links = links;
        this.regional = regional;
        this.windowWeeks = windowWeeks;
        this.maxMatchesPerPlayer = maxMatchesPerPlayer;
    }

    public void collectAll() {
        List<CollectedPlayer> pending = players.findByCompletedAtIsNull();
        int index = 0;
        for (CollectedPlayer player : pending) {
            index++;
            try {
                collect(player);
                log.info("Collected player " + index + " of " + pending.size());
            } catch (RuntimeException e) {
                log.warning("Player " + player.getPseudonymId() + " left for the next run: " + e.getMessage());
            }
        }
    }

    void collect(CollectedPlayer player) {
        long since = Instant.now().minus(Duration.ofDays(7L * windowWeeks)).getEpochSecond();
        int start = 0;
        int found = 0;
        boolean truncated = false;
        while (true) {
            int count = Math.min(PAGE_SIZE, maxMatchesPerPlayer - start);
            List<String> ids = client.getOrEmpty(regional,
                    "/lol/match/v5/matches/by-puuid/" + player.getPuuid() + "/ids?startTime=" + since
                            + "&start=" + start + "&count=" + count, STRINGS).block();
            if (ids == null || ids.isEmpty()) {
                break;
            }
            for (String matchId : ids) {
                store(player.getPuuid(), matchId);
            }
            found += ids.size();
            start += count;
            if (ids.size() < count) {
                break;
            }
            if (start >= maxMatchesPerPlayer) {
                truncated = true;
                break;
            }
        }
        player.setMatchCount(found);
        player.setTruncated(truncated);
        player.setCompletedAt(Instant.now());
        players.save(player);
    }

    private void store(String puuid, String matchId) {
        if (!matches.existsById(matchId)) {
            JsonNode body = client.getOrEmpty(regional, "/lol/match/v5/matches/" + matchId, JSON).block();
            JsonNode info = body == null ? null : body.path("info");
            if (info == null || info.isMissingNode() || !info.hasNonNull("gameStartTimestamp")) {
                return;
            }
            matches.save(CollectedMatch.builder()
                    .matchId(matchId)
                    .platformId(info.path("platformId").asText(null))
                    .queueId(info.hasNonNull("queueId") ? info.get("queueId").asInt() : null)
                    .gameVersion(info.path("gameVersion").asText(null))
                    .gameStartTimestamp(info.get("gameStartTimestamp").asLong())
                    .gameEndTimestamp(info.hasNonNull("gameEndTimestamp") ? info.get("gameEndTimestamp").asLong() : null)
                    .gameDuration(info.hasNonNull("gameDuration") ? info.get("gameDuration").asLong() : null)
                    .build());
        }
        if (!links.existsByPuuidAndMatchId(puuid, matchId)) {
            links.save(CollectedPlayerMatch.builder().puuid(puuid).matchId(matchId).build());
        }
    }
}
