package com.schmogelga.middleware.webhook;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** In-memory wamid cache so Meta redeliveries do not trigger a second reply. Lost on restart. */
@Component
public class MessageDeduplicator {

  private final long ttlNanos;
  private final Map<String, Long> seen = new ConcurrentHashMap<>();
  private volatile long lastPurgeNanos = System.nanoTime();

  public MessageDeduplicator(@Value("${webhook.dedup-ttl:10m}") Duration ttl) {
    this.ttlNanos = ttl.toNanos();
  }

  /** Returns true the first time an id is seen within the TTL, false for duplicates. */
  public boolean firstSeen(String messageId) {
    long now = System.nanoTime();
    purgeIfDue(now);
    Long previous = seen.putIfAbsent(messageId, now);
    if (previous == null) {
      return true;
    }
    if (now - previous > ttlNanos) {
      return seen.replace(messageId, previous, now);
    }
    return false;
  }

  private void purgeIfDue(long now) {
    if (now - lastPurgeNanos < Math.min(ttlNanos, Duration.ofMinutes(1).toNanos())) {
      return;
    }
    lastPurgeNanos = now;
    seen.values().removeIf(t -> now - t > ttlNanos);
  }
}
