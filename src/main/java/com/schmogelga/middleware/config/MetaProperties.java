package com.schmogelga.middleware.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;

@ConfigurationProperties(prefix = "meta")
public class MetaProperties {

  private String verifyToken = "";
  private String appSecret = "";

  public String getVerifyToken() {
    return verifyToken;
  }

  public void setVerifyToken(String verifyToken) {
    this.verifyToken = verifyToken;
  }

  public String getAppSecret() {
    return appSecret;
  }

  public void setAppSecret(String appSecret) {
    this.appSecret = appSecret;
  }

  public void requireConfigured() {
    if (!StringUtils.hasText(verifyToken)) {
      throw new IllegalStateException("Missing required configuration: META_VERIFY_TOKEN / meta.verify-token");
    }
    if (!StringUtils.hasText(appSecret)) {
      throw new IllegalStateException("Missing required configuration: META_APP_SECRET / meta.app-secret");
    }
  }
}
