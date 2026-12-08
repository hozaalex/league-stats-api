package com.Alex.RiotTrackerApplication.rate;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.function.LongSupplier;

@Component
public class RiotRateLimiter {

    private static final long SHORT_WINDOW_MILLIS = 1000;

    private final int perSecond;
    private final int perLongWindow;
    private final long longWindowMillis;
    private final LongSupplier clock;
    private final Deque<Long> reserved = new ArrayDeque<>();
    private long lastReserved = Long.MIN_VALUE;

    @Autowired
    public RiotRateLimiter(@Value("${riot.rate.per-second:20}") int perSecond,
                           @Value("${riot.rate.per-long-window:100}") int perLongWindow,
                           @Value("${riot.rate.long-window-seconds:120}") int longWindowSeconds) {
        this(perSecond, perLongWindow, Duration.ofSeconds(longWindowSeconds), System::currentTimeMillis);
    }

    public RiotRateLimiter() {
        this(20, 100, 120);
    }

    public RiotRateLimiter(int perSecond, int perLongWindow, Duration longWindow, LongSupplier clock) {
        this.perSecond = perSecond;
        this.perLongWindow = perLongWindow;
        this.longWindowMillis = longWindow.toMillis();
        this.clock = clock;
    }

    public Mono<Void> acquirePermission() {
        return Mono.defer(() -> {
            long delay = reserve();
            if (delay <= 0) {
                return Mono.empty();
            }
            return Mono.delay(Duration.ofMillis(delay)).then();
        });
    }

    public synchronized void penalize(Duration pause) {
        long until = clock.getAsLong() + pause.toMillis();
        if (until > lastReserved) {
            lastReserved = until;
        }
    }

    private synchronized long reserve() {
        long now = clock.getAsLong();
        long slot = Math.max(now, lastReserved);
        slot = Math.max(slot, earliestAfter(perSecond, SHORT_WINDOW_MILLIS));
        slot = Math.max(slot, earliestAfter(perLongWindow, longWindowMillis));
        lastReserved = slot;
        reserved.addLast(slot);
        int keep = Math.max(perSecond, perLongWindow);
        while (reserved.size() > keep) {
            reserved.removeFirst();
        }
        return slot - now;
    }

    private long earliestAfter(int limit, long windowMillis) {
        if (reserved.size() < limit) {
            return Long.MIN_VALUE;
        }
        long[] values = reserved.stream().mapToLong(Long::longValue).toArray();
        return values[values.length - limit] + windowMillis;
    }
}
