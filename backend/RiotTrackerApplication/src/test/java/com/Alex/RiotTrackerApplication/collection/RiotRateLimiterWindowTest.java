package com.Alex.RiotTrackerApplication.collection;

import com.Alex.RiotTrackerApplication.rate.RiotRateLimiter;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertTrue;

class RiotRateLimiterWindowTest {

    @Test
    void longWindowCapsRequestsEvenWhenPerSecondLimitAllows() {
        RiotRateLimiter limiter = new RiotRateLimiter(5, 8, Duration.ofSeconds(3), System::currentTimeMillis);
        long start = System.currentTimeMillis();
        for (int i = 0; i < 8; i++) {
            limiter.acquirePermission().block();
        }
        long afterEight = System.currentTimeMillis() - start;
        limiter.acquirePermission().block();
        long afterNine = System.currentTimeMillis() - start;
        assertTrue(afterEight >= 900 && afterEight < 2500, "eight took " + afterEight);
        assertTrue(afterNine >= 2900, "ninth took " + afterNine);
    }

    @Test
    void penaltyDelaysNextPermission() {
        RiotRateLimiter limiter = new RiotRateLimiter();
        limiter.penalize(Duration.ofSeconds(1));
        long start = System.currentTimeMillis();
        limiter.acquirePermission().block();
        assertTrue(System.currentTimeMillis() - start >= 900);
    }
}
