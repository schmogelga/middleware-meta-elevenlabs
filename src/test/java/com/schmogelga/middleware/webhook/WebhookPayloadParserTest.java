package com.schmogelga.middleware.webhook;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.jupiter.api.Test;

class WebhookPayloadParserTest {

  private final ObjectMapper mapper = new ObjectMapper();
  private final WebhookPayloadParser parser = new WebhookPayloadParser();

  @Test
  void extractsFromIdTextPhoneNumberId() throws Exception {
    String json =
        """
        {
          "object": "whatsapp_business_account",
          "entry": [
            {
              "changes": [
                {
                  "field": "messages",
                  "value": {
                    "metadata": { "phone_number_id": "1234567890" },
                    "contacts": [{ "wa_id": "5511999999999" }],
                    "messages": [
                      {
                        "from": "5511999999999",
                        "id": "wamid.TEST123",
                        "timestamp": "1700000000",
                        "type": "text",
                        "text": { "body": "olá fase 1" }
                      }
                    ]
                  }
                }
              ]
            }
          ]
        }
        """;

    JsonNode body = mapper.readTree(json);
    List<InboundTextMessage> msgs = parser.extractInboundTextMessages(body);
    assertEquals(1, msgs.size());
    assertEquals(
        new InboundTextMessage("5511999999999", "wamid.TEST123", "olá fase 1", "1234567890"),
        msgs.getFirst());
  }

  @Test
  void ignoresStatusOnlyPayloads() throws Exception {
    String json =
        """
        {
          "object": "whatsapp_business_account",
          "entry": [
            {
              "changes": [
                {
                  "field": "messages",
                  "value": {
                    "metadata": { "phone_number_id": "1234567890" },
                    "statuses": [{ "id": "wamid.OUT", "status": "delivered" }]
                  }
                }
              ]
            }
          ]
        }
        """;

    JsonNode body = mapper.readTree(json);
    assertTrue(parser.extractInboundTextMessages(body).isEmpty());
  }
}
