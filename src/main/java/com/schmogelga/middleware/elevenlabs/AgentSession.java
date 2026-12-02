package com.schmogelga.middleware.elevenlabs;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * One long-lived ElevenLabs agent conversation (one WebSocket). Turns are strictly sequential: the
 * owner must not call {@link #ask} concurrently. Events outside the current turn (stale, repeated
 * or late {@code agent_response}, audio, etc.) are ignored; pings are always answered.
 */
final class AgentSession implements WebSocket.Listener {

  private final ObjectMapper objectMapper;
  private final StringBuilder buffer = new StringBuilder();
  private final Object sendLock = new Object();
  private CompletableFuture<?> sendChain = CompletableFuture.completedFuture(null);
  private volatile WebSocket webSocket;
  private volatile boolean closed;
  private volatile String closeDetail = "session closed";
  private volatile CompletableFuture<String> turn;
  private long lastEventId = -1;

  AgentSession(ObjectMapper objectMapper) {
    this.objectMapper = objectMapper;
  }

  void attach(WebSocket webSocket) {
    this.webSocket = webSocket;
  }

  boolean isOpen() {
    WebSocket ws = webSocket;
    return !closed && ws != null && !ws.isInputClosed() && !ws.isOutputClosed();
  }

  /** Sends (optionally the init and) the user message and waits for this turn's agent_response. */
  String ask(String userText, ObjectNode init, Duration timeout) {
    CompletableFuture<String> current = new CompletableFuture<>();
    turn = current;
    try {
      if (closed) {
        throw new ConnectionLostException(closeDetail);
      }
      if (init != null) {
        send(init.toString());
      }
      send(
          objectMapper.createObjectNode().put("type", "user_message").put("text", userText).toString());
      return current.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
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
      turn = null;
    }
  }

  void close() {
    closed = true;
    failTurn(new ConnectionLostException(closeDetail));
    WebSocket ws = webSocket;
    if (ws != null && !ws.isOutputClosed()) {
      ws.sendClose(WebSocket.NORMAL_CLOSURE, "done");
    }
  }

  private void send(String json) {
    WebSocket ws = webSocket;
    synchronized (sendLock) {
      sendChain =
          sendChain
              .handle((r, t) -> null)
              .thenCompose(v -> ws.sendText(json, true))
              .whenComplete(
                  (r, err) -> {
                    if (err != null) {
                      failTurn(
                          new ConnectionLostException(
                              "send failed: " + err.getClass().getSimpleName()));
                    }
                  });
    }
  }

  private void failTurn(ElevenLabsException error) {
    CompletableFuture<String> current = turn;
    if (current != null) {
      current.completeExceptionally(error);
    }
  }

  @Override
  public void onOpen(WebSocket webSocket) {
    this.webSocket = webSocket;
    webSocket.request(1);
  }

  @Override
  public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
    buffer.append(data);
    if (last) {
      String message = buffer.toString();
      buffer.setLength(0);
      handle(message);
    }
    webSocket.request(1);
    return null;
  }

  private void handle(String message) {
    try {
      JsonNode node = objectMapper.readTree(message);
      switch (node.path("type").asText()) {
        case "ping" -> {
          ObjectNode pong = objectMapper.createObjectNode().put("type", "pong");
          pong.set("event_id", node.path("ping_event").path("event_id"));
          send(pong.toString());
        }
        case "agent_response" -> onAgentResponse(node.path("agent_response_event"));
        case "error" -> failTurn(new ElevenLabsException("Agent error event: " + node));
        default -> {}
      }
    } catch (IOException e) {
      failTurn(new ElevenLabsException("Invalid JSON from agent socket"));
    }
  }

  private void onAgentResponse(JsonNode event) {
    String text = event.path("agent_response").asText("");
    long eventId = event.path("event_id").asLong(-1);
    boolean stale = eventId >= 0 && eventId <= lastEventId;
    if (eventId >= 0) {
      lastEventId = Math.max(lastEventId, eventId);
    }
    CompletableFuture<String> current = turn;
    if (!stale && current != null && !current.isDone() && !text.isBlank()) {
      current.complete(text);
    }
  }

  @Override
  public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
    closeDetail = "Socket closed before response: " + statusCode + " " + reason;
    closed = true;
    failTurn(new ConnectionLostException(closeDetail));
    return null;
  }

  @Override
  public void onError(WebSocket webSocket, Throwable error) {
    closeDetail = "WebSocket error: " + error.getClass().getSimpleName();
    closed = true;
    failTurn(new ConnectionLostException(closeDetail));
  }
}
