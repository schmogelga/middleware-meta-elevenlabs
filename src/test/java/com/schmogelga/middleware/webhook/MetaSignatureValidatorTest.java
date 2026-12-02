package com.schmogelga.middleware.webhook;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class MetaSignatureValidatorTest {

  private final MetaSignatureValidator validator = new MetaSignatureValidator();
  private final String secret = "test-app-secret";
  private final byte[] body =
      "{\"object\":\"whatsapp_business_account\"}".getBytes(StandardCharsets.UTF_8);

  @Test
  void acceptsValidSha256HmacHeader() {
    String digest = MetaSignatureValidator.hmacSha256Hex(body, secret);
    assertTrue(validator.isValid(body, "sha256=" + digest, secret));
  }

  @Test
  void rejectsMissingOrMalformedHeaders() {
    assertFalse(validator.isValid(body, null, secret));
    assertFalse(validator.isValid(body, "md5=abc", secret));
    assertFalse(validator.isValid(body, "sha256=deadbeef", secret));
  }
}
