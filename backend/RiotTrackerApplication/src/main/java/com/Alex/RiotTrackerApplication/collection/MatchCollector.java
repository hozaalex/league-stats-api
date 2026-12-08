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
    private final int matchesPerPlayer;
    private final int rankedQueueId;

    public MatchCollector(RiotApiClient client,
                          CollectedPlayerRepository players,
                          CollectedMatchRepository matches,
                          CollectedPlayerMatchRepository links,
                          @Value("${collection.regional:europe}") String regional,
                          @Value("${collection.matches-per-player:100}") int matchesPerPlayer,
                          @Value("${collection.queue-id:420}") int rankedQueueId) {
        this.client = client;
        this.players = players;
        this.matches = matches;
        this.links = links;
        this.regional = regional;
        this.matchesPerPlayer = matchesPerPlayer;
        this.rankedQueueId = rankedQueueId;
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
        int start = 0;
        while (start < matchesPerPlayer) {
            int count = Math.min(PAGE_SIZE, matchesPerPlayer - start);
            List<String> ids = client.getOrEmpty(regional,
                    "/lol/match/v5/matches/by-puuid/" + player.getPuuid() + "/ids?queue=" + rankedQueueId
                            + "&start=" + start + "&count=" + count, STRINGS).block();
            if (ids == null || ids.isEmpty()) {
                break;
            }
            for (String matchId : ids) {
                store(player.getPuuid(), matchId);
            }
            if (ids.size() < count) {
                break;
            }
            start += count;
        }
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
