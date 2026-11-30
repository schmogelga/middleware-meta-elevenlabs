package com.schmogelga.middleware.webhook;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Minimal Meta WhatsApp Cloud API webhook payload parsing (Phase 1).
 * See: https://developers.facebook.com/documentation/business-messaging/whatsapp/webhooks/reference/messages/
 */
@Component
public class WebhookPayloadParser {

  /** Extract inbound text messages; ignore statuses and non-text types. */
  public List<InboundTextMessage> extractInboundTextMessages(JsonNode body) {
    List<InboundTextMessage> results = new ArrayList<>();
    if (body == null || body.isNull()) {
      return results;
    }

    JsonNode entry = body.path("entry");
    if (!entry.isArray()) {
      return results;
    }

    for (JsonNode entryNode : entry) {
      JsonNode changes = entryNode.path("changes");
      if (!changes.isArray()) {
        continue;
      }
      for (JsonNode change : changes) {
        JsonNode value = change.path("value");
        if (value.isMissingNode() || value.isNull()) {
          continue;
        }

        JsonNode statuses = value.path("statuses");
        JsonNode messages = value.path("messages");
        // Status delivery receipts — ignore for Phase 1 when no messages present
        if (statuses.isArray() && statuses.size() > 0 && (!messages.isArray() || messages.isEmpty())) {
          continue;
        }

        String phoneNumberId = value.path("metadata").path("phone_number_id").asText("");

        if (!messages.isArray()) {
          continue;
        }
        for (JsonNode message : messages) {
          if (!"text".equals(message.path("type").asText(null))) {
            continue;
          }
          String from = textOrNull(message.path("from"));
          String id = textOrNull(message.path("id"));
          String text = textOrNull(message.path("text").path("body"));
          if (from == null || id == null || text == null) {
            continue;
          }
          results.add(new InboundTextMessage(from, id, text, phoneNumberId));
        }
      }
    }

    return results;
  }

  private static String textOrNull(JsonNode node) {
    if (node == null || node.isMissingNode() || node.isNull()) {
      return null;
    }
    String value = node.asText(null);
    return value;
  }
}
