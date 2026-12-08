package com.Alex.RiotTrackerApplication.collection.repository;

import com.Alex.RiotTrackerApplication.collection.model.CollectedMatch;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CollectedMatchRepository extends JpaRepository<CollectedMatch, String> {
}
