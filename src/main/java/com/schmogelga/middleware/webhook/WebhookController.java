package com.schmogelga.middleware.webhook;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.schmogelga.middleware.config.MetaProperties;
import com.schmogelga.middleware.reply.PerKeySerialExecutor;
import com.schmogelga.middleware.reply.ReplyService;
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
  private final ReplyService replyService;
  private final PerKeySerialExecutor replyExecutor;
  private final MessageDeduplicator deduplicator;

  public WebhookController(
      MetaProperties metaProperties,
      MetaSignatureValidator signatureValidator,
      WebhookPayloadParser payloadParser,
      ObjectMapper objectMapper,
      ReplyService replyService,
      PerKeySerialExecutor replyExecutor,
      MessageDeduplicator deduplicator) {
    this.metaProperties = metaProperties;
    this.signatureValidator = signatureValidator;
    this.payloadParser = payloadParser;
    this.objectMapper = objectMapper;
    this.replyService = replyService;
    this.replyExecutor = replyExecutor;
    this.deduplicator = deduplicator;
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
   * Validates signature, logs text messages, hands each one to the ElevenLabs -> WhatsApp reply
   * flow (asynchronously) and always acks 200.
   */
  @PostMapping(value = "/webhook", consumes = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<Void> receive(
      @RequestHeader(value = "X-Hub-Signature-256", required = false) String signature,
      @RequestBody byte[] rawBody) {

    if (!signatureValidator.isValid(rawBody, signature, metaProperties.getAppSecret())) {
      log.warn("[webhook] POST invalid signature");
      return ResponseEntity.status(401).build();
    }

    // Ack stays cheap — Meta retries on slow/non-200 responses. Replies run on replyExecutor.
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
        dispatchReply(msg);
      }
      if (messages.isEmpty()) {
        log.info("[webhook] POST acknowledged (no text messages; statuses ignored)");
      }
    } catch (Exception e) {
      log.error("[webhook] failed to parse payload after signature OK", e);
    }

    return ResponseEntity.ok().build();
  }

  private void dispatchReply(InboundTextMessage msg) {
    if (!deduplicator.firstSeen(msg.id())) {
      log.info("[webhook] duplicate message id={} ignored", msg.id());
      return;
    }
    try {
      replyExecutor.execute(msg.from(), () -> replyService.handle(msg));
    } catch (RuntimeException e) {
      log.error("[webhook] failed to schedule reply for message id={}", msg.id(), e);
    }
  }

  @GetMapping("/health")
  public Map<String, Object> health() {
    return Map.of("ok", true, "phase", 2);
  }
}
