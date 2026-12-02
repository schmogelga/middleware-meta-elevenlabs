package com.schmogelga.middleware.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;

@ConfigurationProperties(prefix = "whatsapp")
public class WhatsAppProperties {

  private String accessToken = "";
  private String phoneNumberId = "";
  private String graphBaseUrl = "https://graph.facebook.com";
  private String graphApiVersion = "v21.0";

  public String getAccessToken() {
    return accessToken;
  }

  public void setAccessToken(String accessToken) {
    this.accessToken = accessToken;
  }

  public String getPhoneNumberId() {
    return phoneNumberId;
  }

  public void setPhoneNumberId(String phoneNumberId) {
    this.phoneNumberId = phoneNumberId;
  }

  public String getGraphBaseUrl() {
    return graphBaseUrl;
  }

  public void setGraphBaseUrl(String graphBaseUrl) {
    this.graphBaseUrl = graphBaseUrl;
  }

  public String getGraphApiVersion() {
    return graphApiVersion;
  }

  public void setGraphApiVersion(String graphApiVersion) {
    this.graphApiVersion = graphApiVersion;
  }

  public boolean isConfigured() {
    return StringUtils.hasText(accessToken) && StringUtils.hasText(phoneNumberId);
  }
}
