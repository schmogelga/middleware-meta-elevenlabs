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
  private final WhatsAppProperties whatsAppProperties;
  private final ElevenLabsProperties elevenLabsProperties;

  public MetaStartupValidator(
      MetaProperties metaProperties,
      WhatsAppProperties whatsAppProperties,
      ElevenLabsProperties elevenLabsProperties) {
    this.metaProperties = metaProperties;
    this.whatsAppProperties = whatsAppProperties;
    this.elevenLabsProperties = elevenLabsProperties;
  }

  @Override
  public void run(ApplicationArguments args) {
    metaProperties.requireConfigured();
    if (!whatsAppProperties.isConfigured()) {
      log.warn(
          "WHATSAPP_ACCESS_TOKEN / WHATSAPP_PHONE_NUMBER_ID missing — replies will fail until set");
    }
    if (!elevenLabsProperties.isConfigured()) {
      log.warn("ELEVENLABS_API_KEY / ELEVENLABS_AGENT_ID missing — replies will fail until set");
    }
    log.info("Phase 2 webhook ready — GET/POST /webhook, GET /health");
  }
}
