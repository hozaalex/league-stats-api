package com.Alex.RiotTrackerApplication.collection.repository;

import com.Alex.RiotTrackerApplication.collection.model.CollectedPlayerMatch;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CollectedPlayerMatchRepository extends JpaRepository<CollectedPlayerMatch, Long> {

    boolean existsByPuuidAndMatchId(String puuid, String matchId);

    long countByPuuid(String puuid);
}
