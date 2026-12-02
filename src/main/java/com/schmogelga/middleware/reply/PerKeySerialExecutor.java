package com.schmogelga.middleware.reply;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.Executor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

/** Runs tasks of the same key one at a time, in submission order; different keys run in parallel. */
@Component
public class PerKeySerialExecutor {

  private static final Logger log = LoggerFactory.getLogger(PerKeySerialExecutor.class);

  private final Executor delegate;
  private final Map<String, Queue<Runnable>> queues = new HashMap<>();

  public PerKeySerialExecutor(@Qualifier("replyExecutor") Executor delegate) {
    this.delegate = delegate;
  }

  public void execute(String key, Runnable task) {
    synchronized (this) {
      Queue<Runnable> queue = queues.get(key);
      if (queue != null) {
        queue.add(task);
        return;
      }
      queue = new ArrayDeque<>();
      queue.add(task);
      queues.put(key, queue);
    }
    try {
      delegate.execute(() -> drain(key));
    } catch (RuntimeException e) {
      synchronized (this) {
        queues.remove(key);
      }
      throw e;
    }
  }

  private void drain(String key) {
    while (true) {
      Runnable task;
      synchronized (this) {
        task = queues.get(key).poll();
        if (task == null) {
          queues.remove(key);
          return;
        }
      }
      try {
        task.run();
      } catch (Throwable t) {
        log.error("[reply] task failed for key={}", key, t);
      }
    }
  }
}
