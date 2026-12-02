package com.schmogelga.middleware.elevenlabs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.schmogelga.middleware.config.ElevenLabsProperties;
import java.time.Duration;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ElevenLabsWebSocketAgentClientTest {

  private final ObjectMapper mapper = new ObjectMapper();
  private MockWebServer server;
  private ElevenLabsProperties props;
  private final BlockingQueue<String> clientMessages = new LinkedBlockingQueue<>();

  @BeforeEach
  void setUp() throws Exception {
    server = new MockWebServer();
    server.start();
    props = new ElevenLabsProperties();
    props.setApiKey("test-api-key");
    props.setAgentId("agent_123");
    props.setBaseUrl(server.url("/").toString().replaceAll("/$", ""));
    props.setResponseTimeout(Duration.ofSeconds(5));
    props.setGreetingGrace(Duration.ofMillis(300));
  }

  @AfterEach
  void tearDown() throws Exception {
    server.shutdown();
  }

  private void enqueueSignedUrl() {
    String wsUrl = server.url("/v1/convai/conversation?agent_id=agent_123&token=t").toString().replaceFirst("^http", "ws");
    server.enqueue(
        new MockResponse()
            .setHeader("Content-Type", "application/json")
            .setBody("{\"signed_url\":\"" + wsUrl + "\"}"));
  }

  private static String agentResponse(String text) {
    return "{\"type\":\"agent_response\",\"agent_response_event\":{\"agent_response\":\""
        + text
        + "\",\"event_id\":2}}";
  }

  private WebSocketListener agentListener(
      String answer, boolean replyToUserMessage, String greeting, boolean rejectTextOnly) {
    return new WebSocketListener() {
      @Override
      public void onMessage(WebSocket ws, String text) {
        clientMessages.add(text);
        try {
          JsonNode node = mapper.readTree(text);
          String type = node.path("type").asText();
          if ("conversation_initiation_client_data".equals(type)) {
            if (rejectTextOnly && node.has("conversation_config_override")) {
              ws.close(1008, "Override for field 'text_only' is not allowed by config.");
              return;
            }
            ws.send("{\"type\":\"conversation_initiation_metadata\",\"conversation_initiation_metadata_event\":{}}");
          } else if ("user_message".equals(type) && replyToUserMessage) {
            ws.send("{\"type\":\"ping\",\"ping_event\":{\"event_id\":7}}");
            ws.send(agentResponse(answer));
          }
        } catch (Exception e) {
          throw new IllegalStateException(e);
        }
      }

      @Override
      public void onClosing(WebSocket ws, int code, String reason) {
        ws.close(code, reason);
      }

      @Override
      public void onFailure(WebSocket ws, Throwable t, Response response) {}
    };
  }

  @Test
  void returnsAgentResponseInTextOnlyMode() throws Exception {
    enqueueSignedUrl();
    server.enqueue(new MockResponse().withWebSocketUpgrade(agentListener("Olá, posso ajudar?", true, "Oi! Sou o assistente.", false)));

    String answer = new ElevenLabsWebSocketAgentClient(props, mapper).ask("oi");

    assertThat(answer).isEqualTo("Olá, posso ajudar?");

    RecordedRequest signedUrlRequest = server.takeRequest(1, TimeUnit.SECONDS);
    assertThat(signedUrlRequest.getPath())
        .isEqualTo("/v1/convai/conversation/get-signed-url?agent_id=agent_123");
    assertThat(signedUrlRequest.getHeader("xi-api-key")).isEqualTo("test-api-key");

    JsonNode init = mapper.readTree(clientMessages.poll(1, TimeUnit.SECONDS));
    assertThat(init.path("type").asText()).isEqualTo("conversation_initiation_client_data");
    assertThat(init.at("/conversation_config_override/conversation/text_only").asBoolean()).isTrue();
    assertThat(init.toString()).doesNotContain("first_message");
    assertThat(init.path("conversation_config_override").path("agent").isMissingNode()).isTrue();
    JsonNode userMessage = mapper.readTree(clientMessages.poll(1, TimeUnit.SECONDS));
    assertThat(userMessage.path("type").asText()).isEqualTo("user_message");
    assertThat(userMessage.path("text").asText()).isEqualTo("oi");
    JsonNode pong = mapper.readTree(clientMessages.poll(1, TimeUnit.SECONDS));
    assertThat(pong.path("type").asText()).isEqualTo("pong");
    assertThat(pong.path("event_id").asInt()).isEqualTo(7);
  }

  @Test
  void retriesWithoutOverrideWhenTextOnlyIsRejected() throws Exception {
    enqueueSignedUrl();
    server.enqueue(new MockResponse().withWebSocketUpgrade(agentListener("x", true, null, true)));
    server.enqueue(new MockResponse().withWebSocketUpgrade(agentListener("resposta", true, null, true)));

    String answer = new ElevenLabsWebSocketAgentClient(props, mapper).ask("oi");

    assertThat(answer).isEqualTo("resposta");
    JsonNode first = mapper.readTree(clientMessages.poll(1, TimeUnit.SECONDS));
    assertThat(first.has("conversation_config_override")).isTrue();
    JsonNode second = mapper.readTree(clientMessages.poll(1, TimeUnit.SECONDS));
    assertThat(second.toString())
        .isEqualTo("{\"type\":\"conversation_initiation_client_data\"}");
    assertThat(server.getRequestCount()).isEqualTo(3);
  }

  @Test
  void failsWhenSignedUrlRequestIsRejected() {
    server.enqueue(new MockResponse().setResponseCode(401).setBody("{\"detail\":\"invalid key\"}"));

    assertThatThrownBy(() -> new ElevenLabsWebSocketAgentClient(props, mapper).ask("oi"))
        .isInstanceOf(ElevenLabsException.class)
        .hasMessageContaining("401")
        .hasMessageNotContaining("test-api-key");
  }

  @Test
  void timesOutWhenAgentNeverAnswers() {
    props.setResponseTimeout(Duration.ofMillis(500));
    enqueueSignedUrl();
    server.enqueue(new MockResponse().withWebSocketUpgrade(agentListener("unused", false, null, false)));

    assertThatThrownBy(() -> new ElevenLabsWebSocketAgentClient(props, mapper).ask("oi"))
        .isInstanceOf(ElevenLabsException.class)
        .hasMessageContaining("Timed out");
  }

  @Test
  void failsWhenNotConfigured() {
    assertThatThrownBy(
            () -> new ElevenLabsWebSocketAgentClient(new ElevenLabsProperties(), mapper).ask("oi"))
        .isInstanceOf(ElevenLabsException.class);
  }
}
