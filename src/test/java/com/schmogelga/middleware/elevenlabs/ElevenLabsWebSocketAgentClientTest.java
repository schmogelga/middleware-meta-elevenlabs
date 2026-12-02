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
      String answer, boolean replyToUserMessage, boolean rejectInit) {
    return new WebSocketListener() {
      @Override
      public void onMessage(WebSocket ws, String text) {
        clientMessages.add(text);
        try {
          JsonNode node = mapper.readTree(text);
          String type = node.path("type").asText();
          if ("conversation_initiation_client_data".equals(type)) {
            if (rejectInit) {
              ws.close(1008, "Override for field 'text_only' is not allowed by config.");
            }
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
  void sendsBareInitThenUserMessageImmediatelyByDefault() throws Exception {
    enqueueSignedUrl();
    server.enqueue(new MockResponse().withWebSocketUpgrade(agentListener("Olá, posso ajudar?", true, false)));

    String answer = new ElevenLabsWebSocketAgentClient(props, mapper).ask("oi");

    assertThat(answer).isEqualTo("Olá, posso ajudar?");

    RecordedRequest signedUrlRequest = server.takeRequest(1, TimeUnit.SECONDS);
    assertThat(signedUrlRequest.getPath())
        .isEqualTo("/v1/convai/conversation/get-signed-url?agent_id=agent_123");
    assertThat(signedUrlRequest.getHeader("xi-api-key")).isEqualTo("test-api-key");

    String init = clientMessages.poll(1, TimeUnit.SECONDS);
    assertThat(init).isEqualTo("{\"type\":\"conversation_initiation_client_data\"}");
    JsonNode userMessage = mapper.readTree(clientMessages.poll(1, TimeUnit.SECONDS));
    assertThat(userMessage.path("type").asText()).isEqualTo("user_message");
    assertThat(userMessage.path("text").asText()).isEqualTo("oi");
    JsonNode pong = mapper.readTree(clientMessages.poll(1, TimeUnit.SECONDS));
    assertThat(pong.path("type").asText()).isEqualTo("pong");
    assertThat(pong.path("event_id").asInt()).isEqualTo(7);
  }

  @Test
  void textOnlyEnabledAddsOnlyTextOnlyOverride() throws Exception {
    props.setTextOnly(true);
    enqueueSignedUrl();
    server.enqueue(new MockResponse().withWebSocketUpgrade(agentListener("ok", true, false)));

    new ElevenLabsWebSocketAgentClient(props, mapper).ask("oi");

    assertThat(clientMessages.poll(1, TimeUnit.SECONDS))
        .isEqualTo(
            "{\"type\":\"conversation_initiation_client_data\",\"conversation_config_override\":{\"conversation\":{\"text_only\":true}}}");
  }

  @Test
  void rejectedInitIsReportedAndSessionIsNotReopened() {
    props.setTextOnly(true);
    enqueueSignedUrl();
    server.enqueue(new MockResponse().withWebSocketUpgrade(agentListener("x", true, true)));

    assertThatThrownBy(() -> new ElevenLabsWebSocketAgentClient(props, mapper).ask("oi"))
        .isInstanceOf(ElevenLabsException.class)
        .hasMessageContaining("1008")
        .hasMessageContaining("Override");

    // signed-url request + exactly one WebSocket upgrade
    assertThat(server.getRequestCount()).isEqualTo(2);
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
    server.enqueue(new MockResponse().withWebSocketUpgrade(agentListener("unused", false, false)));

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
