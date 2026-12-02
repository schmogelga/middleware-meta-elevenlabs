package com.schmogelga.middleware.webhook;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.schmogelga.middleware.elevenlabs.ElevenLabsAgentClient;
import com.schmogelga.middleware.elevenlabs.ElevenLabsException;
import com.schmogelga.middleware.whatsapp.WhatsAppSender;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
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
  @MockitoBean private ElevenLabsAgentClient agentClient;
  @MockitoBean private WhatsAppSender whatsAppSender;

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

  private static String textPayload(String wamid) {
    return TEXT_PAYLOAD_TEMPLATE.replace("wamid.TEST123", wamid);
  }

  private static final String TEXT_PAYLOAD_TEMPLATE =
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

  private void postSigned(String json, org.springframework.test.web.servlet.ResultMatcher expected) throws Exception {
    byte[] body = json.getBytes(StandardCharsets.UTF_8);
    String digest = MetaSignatureValidator.hmacSha256Hex(body, "test-app-secret");
    mockMvc
        .perform(
            post("/webhook")
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Hub-Signature-256", "sha256=" + digest)
                .content(body))
        .andExpect(expected);
  }

  @Test
  void postAcceptsValidSignatureAndRepliesWithAgentAnswer() throws Exception {
    when(agentClient.ask("5511999999999", "olá fase 1")).thenReturn("resposta do agente");

    postSigned(textPayload("wamid.A"), status().isOk());

    verify(whatsAppSender, timeout(2000)).sendText("5511999999999", "resposta do agente");
  }

  @Test
  void postStillReturns200WhenElevenLabsFails() throws Exception {
    when(agentClient.ask(any(), any())).thenThrow(new ElevenLabsException("down"));

    postSigned(textPayload("wamid.B"), status().isOk());

    verify(agentClient, timeout(2000)).ask("5511999999999", "olá fase 1");
    verify(whatsAppSender, never()).sendText(any(), any());
  }

  @Test
  void postStillReturns200WhenGraphApiFails() throws Exception {
    when(agentClient.ask(any(), any())).thenReturn("ok");
    org.mockito.Mockito.doThrow(new com.schmogelga.middleware.whatsapp.WhatsAppSendException("500"))
        .when(whatsAppSender)
        .sendText(any(), any());

    postSigned(textPayload("wamid.C"), status().isOk());

    verify(whatsAppSender, timeout(2000)).sendText("5511999999999", "ok");
  }

  @Test
  void redeliveredWamidIsRepliedOnlyOnce() throws Exception {
    when(agentClient.ask(any(), any())).thenReturn("uma vez");

    postSigned(textPayload("wamid.DUP"), status().isOk());
    postSigned(textPayload("wamid.DUP"), status().isOk());

    verify(whatsAppSender, timeout(2000).times(1)).sendText("5511999999999", "uma vez");
    Thread.sleep(300);
    verify(whatsAppSender, times(1)).sendText(any(), any());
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
        .andExpect(jsonPath("$.phase").value(2));
  }
}
