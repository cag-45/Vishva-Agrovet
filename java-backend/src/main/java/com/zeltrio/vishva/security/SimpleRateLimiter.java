package com.zeltrio.vishva.security;

import com.zeltrio.vishva.config.VishvaProperties;
import org.springframework.stereotype.Component;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Lightweight per-IP per-minute fixed-window rate limiter protecting public webhook and CRM endpoints.
 */
@Component
public class SimpleRateLimiter {

    private record Window(long minuteBucket, AtomicInteger count) {}

    private final VishvaProperties properties;
    private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();

    public SimpleRateLimiter(VishvaProperties properties) {
        this.properties = properties;
    }

    public boolean allow(String key) {
        int limit = properties.security() != null && properties.security().rateLimitPerMinute() > 0
                ? properties.security().rateLimitPerMinute()
                : 180;
        long currentMinute = System.currentTimeMillis() / 60_000L;

        Window w = windows.compute(key, (k, existing) -> {
            if (existing == null || existing.minuteBucket() != currentMinute) {
                return new Window(currentMinute, new AtomicInteger(1));
            }
            existing.count().incrementAndGet();
            return existing;
        });

        if (windows.size() > 5000) {
            windows.entrySet().removeIf(e -> e.getValue().minuteBucket() < currentMinute - 1);
        }
        return w.count().get() <= limit;
    }
}
