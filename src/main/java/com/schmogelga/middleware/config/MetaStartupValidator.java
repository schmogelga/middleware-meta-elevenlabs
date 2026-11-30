package com.schmogelga.middleware.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

@Component
public class MetaStartupValidator implements ApplicationRunner {

  private static final Logger log = LoggerFactory.getLogger(MetaStartupValidator.class);

  private final MetaProperties metaProperties;

  public MetaStartupValidator(MetaProperties metaProperties) {
    this.metaProperties = metaProperties;
  }

  @Override
  public void run(ApplicationArguments args) {
    metaProperties.requireConfigured();
    log.info("Phase 1 webhook ready — GET/POST /webhook, GET /health");
  }
}
