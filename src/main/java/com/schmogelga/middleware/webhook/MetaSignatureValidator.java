package com.schmogelga.middleware.webhook;

import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Validate Meta webhook {@code X-Hub-Signature-256} header.
 * Header format: {@code sha256=<hex digest of raw body HMAC-SHA256 with App Secret>}
 */
@Component
public class MetaSignatureValidator {

  private static final String PREFIX = "sha256=";
  private static final String HMAC_SHA256 = "HmacSHA256";

  public boolean isValid(byte[] rawBody, String signatureHeader, String appSecret) {
    if (rawBody == null || !StringUtils.hasText(signatureHeader) || !signatureHeader.startsWith(PREFIX)) {
      return false;
    }
    if (!StringUtils.hasText(appSecret)) {
      return false;
    }

    String expected = hmacSha256Hex(rawBody, appSecret);
    String provided = signatureHeader.substring(PREFIX.length());
    if (expected.length() != provided.length()) {
      return false;
    }

    return MessageDigest.isEqual(
        expected.getBytes(StandardCharsets.UTF_8),
        provided.getBytes(StandardCharsets.UTF_8));
  }

  static String hmacSha256Hex(byte[] rawBody, String appSecret) {
    try {
      Mac mac = Mac.getInstance(HMAC_SHA256);
      mac.init(new SecretKeySpec(appSecret.getBytes(StandardCharsets.UTF_8), HMAC_SHA256));
      byte[] digest = mac.doFinal(rawBody);
      return toHex(digest);
    } catch (NoSuchAlgorithmException | InvalidKeyException e) {
      throw new IllegalStateException("HMAC-SHA256 unavailable", e);
    }
  }

  private static String toHex(byte[] bytes) {
    StringBuilder sb = new StringBuilder(bytes.length * 2);
    for (byte b : bytes) {
      sb.append(String.format("%02x", b));
    }
    return sb.toString();
  }
}
