package com.schmogelga.middleware.reply;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class PerKeySerialExecutorTest {

  private final PerKeySerialExecutor executor =
      new PerKeySerialExecutor(Executors.newVirtualThreadPerTaskExecutor());

  @Test
  void sameKeyRunsInOrderAndNeverConcurrently() throws Exception {
    List<Integer> order = new CopyOnWriteArrayList<>();
    AtomicInteger running = new AtomicInteger();
    AtomicInteger maxRunning = new AtomicInteger();
    CountDownLatch done = new CountDownLatch(5);

    for (int i = 0; i < 5; i++) {
      int n = i;
      executor.execute(
          "5511",
          () -> {
            maxRunning.accumulateAndGet(running.incrementAndGet(), Math::max);
            sleep(30 - n * 5);
            order.add(n);
            running.decrementAndGet();
            done.countDown();
          });
    }

    assertThat(done.await(5, TimeUnit.SECONDS)).isTrue();
    assertThat(order).containsExactly(0, 1, 2, 3, 4);
    assertThat(maxRunning.get()).isEqualTo(1);
  }

  @Test
  void differentKeysRunInParallel() throws Exception {
    CountDownLatch bothStarted = new CountDownLatch(2);
    CountDownLatch release = new CountDownLatch(1);
    CountDownLatch done = new CountDownLatch(2);

    for (String key : List.of("a", "b")) {
      executor.execute(
          key,
          () -> {
            bothStarted.countDown();
            await(release);
            done.countDown();
          });
    }

    assertThat(bothStarted.await(2, TimeUnit.SECONDS)).isTrue();
    release.countDown();
    assertThat(done.await(2, TimeUnit.SECONDS)).isTrue();
  }

  @Test
  void failingTaskDoesNotBlockNextTaskOfSameKey() throws Exception {
    CountDownLatch done = new CountDownLatch(1);
    executor.execute("k", () -> {
      throw new IllegalStateException("boom");
    });
    executor.execute("k", done::countDown);

    assertThat(done.await(2, TimeUnit.SECONDS)).isTrue();
  }

  private static void sleep(long ms) {
    try {
      Thread.sleep(Math.max(ms, 1));
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  private static void await(CountDownLatch latch) {
    try {
      latch.await(5, TimeUnit.SECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }
}
