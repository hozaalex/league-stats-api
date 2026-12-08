package com.Alex.RiotTrackerApplication.collection;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.logging.Logger;

@Component
@ConditionalOnProperty(name = "collection.enabled", havingValue = "true")
public class CollectionRunner implements ApplicationRunner {

    private static final Logger log = Logger.getLogger(CollectionRunner.class.getName());

    private final PlayerSampler sampler;
    private final MatchCollector collector;

    public CollectionRunner(PlayerSampler sampler, MatchCollector collector) {
        this.sampler = sampler;
        this.collector = collector;
    }

    @Override
    public void run(ApplicationArguments args) {
        log.info("Collection started");
        sampler.loadSeeds();
        sampler.sampleAll();
        collector.collectAll();
        log.info("Collection finished");
    }
}
