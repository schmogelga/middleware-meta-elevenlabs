package com.schmogelga.middleware.webhook;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.schmogelga.middleware.config.MetaProperties;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class WebhookController {

  private static final Logger log = LoggerFactory.getLogger(WebhookController.class);

  private final MetaProperties metaProperties;
  private final MetaSignatureValidator signatureValidator;
  private final WebhookPayloadParser payloadParser;
  private final ObjectMapper objectMapper;

  public WebhookController(
      MetaProperties metaProperties,
      MetaSignatureValidator signatureValidator,
      WebhookPayloadParser payloadParser,
      ObjectMapper objectMapper) {
    this.metaProperties = metaProperties;
    this.signatureValidator = signatureValidator;
    this.payloadParser = payloadParser;
    this.objectMapper = objectMapper;
  }

  /**
   * GET /webhook — Meta subscription verification.
   * Query: hub.mode, hub.verify_token, hub.challenge
   */
  @GetMapping(value = "/webhook", produces = MediaType.TEXT_PLAIN_VALUE)
  public ResponseEntity<String> verify(
      @RequestParam(name = "hub.mode", required = false) String mode,
      @RequestParam(name = "hub.verify_token", required = false) String token,
      @RequestParam(name = "hub.challenge", required = false) String challenge) {

    boolean tokenMatch =
        token != null && token.equals(metaProperties.getVerifyToken());

    if ("subscribe".equals(mode) && tokenMatch && challenge != null) {
      log.info("[webhook] GET verify OK");
      return ResponseEntity.ok(challenge);
    }

    log.warn("[webhook] GET verify failed mode={} tokenMatch={}", mode, tokenMatch);
    return ResponseEntity.status(403).build();
  }

  /**
   * POST /webhook — inbound events (messages, statuses).
   * Phase 1: validate signature, log text messages, ack 200. No reply / no ElevenLabs.
   */
  @PostMapping(value = "/webhook", consumes = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<Void> receive(
      @RequestHeader(value = "X-Hub-Signature-256", required = false) String signature,
      @RequestBody byte[] rawBody) {

    if (!signatureValidator.isValid(rawBody, signature, metaProperties.getAppSecret())) {
      log.warn("[webhook] POST invalid signature");
      return ResponseEntity.status(401).build();
    }

    // Ack immediately after signature check — Meta retries on slow/non-200 responses.
    // Parsing/logging happens before return but stays in-process; keep it cheap for Phase 1.
    try {
      JsonNode body = objectMapper.readTree(rawBody);
      List<InboundTextMessage> messages = payloadParser.extractInboundTextMessages(body);
      for (InboundTextMessage msg : messages) {
        log.info(
            "[webhook] inbound text from={} id={} text={} phone_number_id={}",
            msg.from(),
            msg.id(),
            msg.text(),
            msg.phoneNumberId());
      }
      if (messages.isEmpty()) {
        log.info("[webhook] POST acknowledged (no text messages; statuses ignored)");
      }
    } catch (Exception e) {
      log.error("[webhook] failed to parse payload after signature OK", e);
    }

    return ResponseEntity.ok().build();
  }

  @GetMapping("/health")
  public Map<String, Object> health() {
    return Map.of("ok", true, "phase", 1);
  }
}
