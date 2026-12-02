package com.schmogelga.middleware.webhook;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class MessageDeduplicatorTest {

  @Test
  void secondSightingWithinTtlIsDuplicate() {
    MessageDeduplicator dedup = new MessageDeduplicator(Duration.ofMinutes(10));

    assertThat(dedup.firstSeen("wamid.1")).isTrue();
    assertThat(dedup.firstSeen("wamid.1")).isFalse();
    assertThat(dedup.firstSeen("wamid.2")).isTrue();
  }

  @Test
  void idIsAcceptedAgainAfterTtl() throws Exception {
    MessageDeduplicator dedup = new MessageDeduplicator(Duration.ofMillis(100));

    assertThat(dedup.firstSeen("wamid.1")).isTrue();
    Thread.sleep(250);
    assertThat(dedup.firstSeen("wamid.1")).isTrue();
  }
}
