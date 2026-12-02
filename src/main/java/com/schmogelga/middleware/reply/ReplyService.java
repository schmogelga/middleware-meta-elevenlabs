package com.schmogelga.middleware.reply;

import com.schmogelga.middleware.elevenlabs.ElevenLabsAgentClient;
import com.schmogelga.middleware.webhook.InboundTextMessage;
import com.schmogelga.middleware.whatsapp.WhatsAppSender;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/** Phase 2: inbound text -> ElevenLabs agent -> WhatsApp reply to the same number. */
@Service
public class ReplyService {

  private static final Logger log = LoggerFactory.getLogger(ReplyService.class);

  private final ElevenLabsAgentClient agentClient;
  private final WhatsAppSender whatsAppSender;

  public ReplyService(ElevenLabsAgentClient agentClient, WhatsAppSender whatsAppSender) {
    this.agentClient = agentClient;
    this.whatsAppSender = whatsAppSender;
  }

  /** Never throws: failures are logged so the webhook can keep answering 200 to Meta. */
  public void handle(InboundTextMessage msg) {
    String answer;
    try {
      answer = agentClient.ask(msg.from(), msg.text());
    } catch (Exception e) {
      log.error("[reply] ElevenLabs failed for message id={}: {}", msg.id(), e.getMessage());
      return;
    }

    try {
      whatsAppSender.sendText(msg.from(), answer);
      log.info("[reply] sent reply to={} in_response_to={}", msg.from(), msg.id());
    } catch (Exception e) {
      log.error("[reply] WhatsApp send failed for message id={}: {}", msg.id(), e.getMessage());
    }
  }
}
