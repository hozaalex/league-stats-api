package com.Alex.RiotTrackerApplication.collection.repository;

import com.Alex.RiotTrackerApplication.collection.model.CollectedPlayer;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface CollectedPlayerRepository extends JpaRepository<CollectedPlayer, String> {

    long countByStratumAndSeedFalse(String stratum);

    List<CollectedPlayer> findByCompletedAtIsNull();
}
