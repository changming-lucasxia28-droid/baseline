package com.baseline.ingest;

import java.util.HashMap;
import java.util.Map;

public final class RateLimiter {
    private final long minDelayMs;
    private final Map<String, Long> lastRequest = new HashMap<>();

    public RateLimiter(long minDelayMs) {
        this.minDelayMs = Math.max(0, minDelayMs);
    }

    public synchronized void acquire(String key) {
        if (minDelayMs <= 0) return;
        long now = System.currentTimeMillis();
        Long last = lastRequest.get(key);
        if (last != null) {
            long wait = minDelayMs - (now - last);
            if (wait > 0) {
                try {
                    Thread.sleep(wait);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
            }
        }
        lastRequest.put(key, System.currentTimeMillis());
    }
}
