package com.schmogelga.middleware.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;

@ConfigurationProperties(prefix = "elevenlabs")
public class ElevenLabsProperties {

  private String apiKey = "";
  private String agentId = "";
  private String baseUrl = "https://api.elevenlabs.io";
  private Duration responseTimeout = Duration.ofSeconds(30);
  private Duration greetingGrace = Duration.ofSeconds(2);

  public String getApiKey() {
    return apiKey;
  }

  public void setApiKey(String apiKey) {
    this.apiKey = apiKey;
  }

  public String getAgentId() {
    return agentId;
  }

  public void setAgentId(String agentId) {
    this.agentId = agentId;
  }

  public String getBaseUrl() {
    return baseUrl;
  }

  public void setBaseUrl(String baseUrl) {
    this.baseUrl = baseUrl;
  }

  public Duration getResponseTimeout() {
    return responseTimeout;
  }

  public void setResponseTimeout(Duration responseTimeout) {
    this.responseTimeout = responseTimeout;
  }

  public Duration getGreetingGrace() {
    return greetingGrace;
  }

  public void setGreetingGrace(Duration greetingGrace) {
    this.greetingGrace = greetingGrace;
  }

  public boolean isConfigured() {
    return StringUtils.hasText(apiKey) && StringUtils.hasText(agentId);
  }
}
