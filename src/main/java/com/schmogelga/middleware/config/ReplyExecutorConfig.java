package com.schmogelga.middleware.config;

import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class ReplyExecutorConfig {

  /** Replies run off the request thread so Meta gets its 200 without waiting for ElevenLabs. */
  @Bean(name = "replyExecutor")
  public Executor replyExecutor() {
    return Executors.newVirtualThreadPerTaskExecutor();
  }
}
