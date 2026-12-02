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
  private boolean textOnly = false;
  private Duration sessionIdleTimeout = Duration.ofMinutes(15);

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

  public boolean isTextOnly() {
    return textOnly;
  }

  public void setTextOnly(boolean textOnly) {
    this.textOnly = textOnly;
  }

  public Duration getSessionIdleTimeout() {
    return sessionIdleTimeout;
  }

  public void setSessionIdleTimeout(Duration sessionIdleTimeout) {
    this.sessionIdleTimeout = sessionIdleTimeout;
  }

  public boolean isConfigured() {
    return StringUtils.hasText(apiKey) && StringUtils.hasText(agentId);
  }
}
