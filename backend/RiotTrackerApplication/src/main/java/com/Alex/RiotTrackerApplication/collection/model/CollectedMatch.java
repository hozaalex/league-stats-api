package com.Alex.RiotTrackerApplication.collection.model;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Entity
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "collected_matches")
public class CollectedMatch {

    @Id
    private String matchId;

    private String platformId;

    private Integer queueId;

    private String gameVersion;

    private Long gameStartTimestamp;

    private Long gameEndTimestamp;

    private Long gameDuration;
}
