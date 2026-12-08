package com.Alex.RiotTrackerApplication.collection.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Data
@Entity
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "collected_players")
public class CollectedPlayer {

    @Id
    private String puuid;

    @Column(nullable = false, unique = true)
    private String pseudonymId;

    private String platform;

    private String stratum;

    private String division;

    private boolean seed;

    private boolean nameNormal;

    private Integer rankedGames;

    private Integer matchCount;

    private boolean truncated;

    private Instant selectedAt;

    private Instant completedAt;
}
