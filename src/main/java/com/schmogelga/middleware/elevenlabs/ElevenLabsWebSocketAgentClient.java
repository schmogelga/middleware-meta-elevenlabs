package com.schmogelga.middleware.elevenlabs;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.schmogelga.middleware.config.ElevenLabsProperties;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.springframework.stereotype.Component;

/**
 * One text turn against an ElevenLabs agent: fetches a signed URL (API key stays server-side),
 * opens the agent WebSocket, sends the init message followed immediately by the user message and
 * returns the first {@code agent_response}. One WebSocket (one conversation) per call; no retry.
 * {@code text_only} is requested as an override only when {@code elevenlabs.text-only} is true.
 */
@Component
public class ElevenLabsWebSocketAgentClient implements ElevenLabsAgentClient {

  private final ElevenLabsProperties properties;
  private final ObjectMapper objectMapper;
  private final HttpClient httpClient =
      HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

  public ElevenLabsWebSocketAgentClient(ElevenLabsProperties properties, ObjectMapper objectMapper) {
    this.properties = properties;
    this.objectMapper = objectMapper;
  }

  @Override
  public String ask(String userText) {
    if (!properties.isConfigured()) {
      throw new ElevenLabsException("ELEVENLABS_API_KEY / ELEVENLABS_AGENT_ID not configured");
    }

    URI signedUrl = fetchSignedUrl();
    CompletableFuture<String> reply = new CompletableFuture<>();
    WebSocket ws = null;
    try {
      ws =
          httpClient
              .newWebSocketBuilder()
              .connectTimeout(Duration.ofSeconds(10))
              .buildAsync(signedUrl, new AgentListener(userText, reply))
              .get(15, TimeUnit.SECONDS);
      return reply.get(properties.getResponseTimeout().toMillis(), TimeUnit.MILLISECONDS);
    } catch (TimeoutException e) {
      throw new ElevenLabsException("Timed out waiting for agent response");
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new ElevenLabsException("Interrupted while waiting for agent response");
    } catch (ExecutionException e) {
      Throwable cause = e.getCause() != null ? e.getCause() : e;
      if (cause instanceof ElevenLabsException ex) {
        throw ex;
      }
      throw new ElevenLabsException("WebSocket failure: " + cause.getClass().getSimpleName());
    } finally {
      if (ws != null) {
        ws.sendClose(WebSocket.NORMAL_CLOSURE, "done");
      }
    }
  }

  private URI fetchSignedUrl() {
    URI uri =
        URI.create(
            properties.getBaseUrl()
                + "/v1/convai/conversation/get-signed-url?agent_id="
                + URLEncoder.encode(properties.getAgentId(), StandardCharsets.UTF_8));
    HttpRequest request =
        HttpRequest.newBuilder(uri)
            .header("xi-api-key", properties.getApiKey())
            .timeout(Duration.ofSeconds(10))
            .GET()
            .build();
    try {
      HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
      if (response.statusCode() / 100 != 2) {
        throw new ElevenLabsException(
            "get-signed-url responded " + response.statusCode() + ": " + response.body());
      }
      JsonNode signed = objectMapper.readTree(response.body()).path("signed_url");
      if (!signed.isTextual()) {
        throw new ElevenLabsException("get-signed-url response without signed_url");
      }
      return URI.create(signed.asText());
    } catch (IOException e) {
      throw new ElevenLabsException("get-signed-url request failed: " + e.getClass().getSimpleName());
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new ElevenLabsException("Interrupted while fetching signed url");
    }
  }

  /**
   * Init payload: {@code {"type":"conversation_initiation_client_data"}} plus, only when {@code
   * elevenlabs.text-only} is true, {@code
   * "conversation_config_override":{"conversation":{"text_only":true}}}. Nothing else is overridden
   * (first message etc. come from the agent configuration).
   */
  ObjectNode initPayload() {
    ObjectNode init = objectMapper.createObjectNode().put("type", "conversation_initiation_client_data");
    if (properties.isTextOnly()) {
      init.putObject("conversation_config_override").putObject("conversation").put("text_only", true);
    }
    return init;
  }

  private final class AgentListener implements WebSocket.Listener {

    private final String userText;
    private final CompletableFuture<String> reply;
    private final StringBuilder buffer = new StringBuilder();
    private final Object sendLock = new Object();
    private CompletableFuture<?> sendChain = CompletableFuture.completedFuture(null);

    AgentListener(String userText, CompletableFuture<String> reply) {
      this.userText = userText;
      this.reply = reply;
    }

    private void send(WebSocket webSocket, String json) {
      synchronized (sendLock) {
        sendChain = sendChain.handle((r, t) -> null).thenCompose(v -> webSocket.sendText(json, true));
      }
    }

    @Override
    public void onOpen(WebSocket webSocket) {
      send(webSocket, initPayload().toString());
      send(
          webSocket,
          objectMapper.createObjectNode().put("type", "user_message").put("text", userText).toString());
      webSocket.request(1);
    }

    @Override
    public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
      buffer.append(data);
      if (last) {
        String message = buffer.toString();
        buffer.setLength(0);
        handle(webSocket, message);
      }
      webSocket.request(1);
      return null;
    }

    private void handle(WebSocket webSocket, String message) {
      try {
        JsonNode node = objectMapper.readTree(message);
        switch (node.path("type").asText()) {
          case "ping" -> {
            ObjectNode pong = objectMapper.createObjectNode().put("type", "pong");
            pong.set("event_id", node.path("ping_event").path("event_id"));
            send(webSocket, pong.toString());
          }
          case "agent_response" -> {
            String text = node.path("agent_response_event").path("agent_response").asText("");
            if (!text.isBlank()) {
              reply.complete(text);
            }
          }
          case "error" -> reply.completeExceptionally(
              new ElevenLabsException("Agent error event: " + node));
          default -> {}
        }
      } catch (IOException e) {
        reply.completeExceptionally(new ElevenLabsException("Invalid JSON from agent socket"));
      }
    }

    @Override
    public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
      reply.completeExceptionally(
          new ElevenLabsException("Socket closed before response: " + statusCode + " " + reason));
      return null;
    }

    @Override
    public void onError(WebSocket webSocket, Throwable error) {
      reply.completeExceptionally(
          new ElevenLabsException("WebSocket error: " + error.getClass().getSimpleName()));
    }
  }
}
