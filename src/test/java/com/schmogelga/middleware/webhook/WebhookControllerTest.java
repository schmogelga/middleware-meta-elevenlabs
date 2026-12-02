package com.schmogelga.middleware.webhook;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(
    properties = {
      "meta.verify-token=test-verify-token",
      "meta.app-secret=test-app-secret"
    })
class WebhookControllerTest {

  @Autowired private MockMvc mockMvc;

  @Test
  void verifyReturnsChallengeWhenTokenMatches() throws Exception {
    mockMvc
        .perform(
            get("/webhook")
                .param("hub.mode", "subscribe")
                .param("hub.verify_token", "test-verify-token")
                .param("hub.challenge", "challenge-123"))
        .andExpect(status().isOk())
        .andExpect(content().string("challenge-123"));
  }

  @Test
  void verifyRejectsBadToken() throws Exception {
    mockMvc
        .perform(
            get("/webhook")
                .param("hub.mode", "subscribe")
                .param("hub.verify_token", "wrong")
                .param("hub.challenge", "challenge-123"))
        .andExpect(status().isForbidden());
  }

  @Test
  void postAcceptsValidSignatureAndLogsText() throws Exception {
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
                    "messages": [
                      {
                        "from": "5511999999999",
                        "id": "wamid.TEST123",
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
    byte[] body = json.getBytes(StandardCharsets.UTF_8);
    String digest = MetaSignatureValidator.hmacSha256Hex(body, "test-app-secret");

    mockMvc
        .perform(
            post("/webhook")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Hub-Signature-256", "sha256=" + digest)
                .content(body))
        .andExpect(status().isOk());
  }

  @Test
  void postRejectsInvalidSignature() throws Exception {
    byte[] body = "{\"object\":\"whatsapp_business_account\"}".getBytes(StandardCharsets.UTF_8);

    mockMvc
        .perform(
            post("/webhook")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Hub-Signature-256", "sha256=deadbeef")
                .content(body))
        .andExpect(status().isUnauthorized());
  }

  @Test
  void healthOk() throws Exception {
    mockMvc
        .perform(get("/health"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.ok").value(true))
        .andExpect(jsonPath("$.phase").value(1));
  }
}
