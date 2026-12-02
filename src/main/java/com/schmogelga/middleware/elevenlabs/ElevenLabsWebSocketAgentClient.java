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
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.locks.ReentrantLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Keeps one ElevenLabs agent WebSocket (conversation) open per conversation key (the sender's
 * wa_id). The first message of a key fetches a signed URL, opens the socket and sends the init;
 * later messages reuse the socket and send only {@code user_message}. Calls for the same key are
 * serialized; different keys run in parallel. Sessions close after {@code
 * elevenlabs.session-idle-timeout} of inactivity and are lost on restart. If a reused socket is
 * found dead, one fresh session is opened transparently for that message. Failed turns (timeout,
 * agent error, rejected init) discard the session so later turns start clean.
 */
@Component
public class ElevenLabsWebSocketAgentClient implements ElevenLabsAgentClient, AutoCloseable {

  private static final Logger log = LoggerFactory.getLogger(ElevenLabsWebSocketAgentClient.class);

  private final ElevenLabsProperties properties;
  private final ObjectMapper objectMapper;
  private final HttpClient httpClient =
      HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
  private final Map<String, Entry> entries = new ConcurrentHashMap<>();
  private ScheduledExecutorService sweeper;

  private static final class Entry {
    final ReentrantLock lock = new ReentrantLock(true);
    AgentSession session;
    volatile long lastUsedNanos = System.nanoTime();
  }

  public ElevenLabsWebSocketAgentClient(ElevenLabsProperties properties, ObjectMapper objectMapper) {
    this.properties = properties;
    this.objectMapper = objectMapper;
  }

  @Override
  public String ask(String conversationKey, String userText) {
    if (!properties.isConfigured()) {
      throw new ElevenLabsException("ELEVENLABS_API_KEY / ELEVENLABS_AGENT_ID not configured");
    }
    ensureSweeper();
    while (true) {
      Entry entry = entries.computeIfAbsent(conversationKey, k -> new Entry());
      entry.lock.lock();
      try {
        if (entries.get(conversationKey) != entry) {
          continue;
        }
        return askLocked(conversationKey, entry, userText);
      } finally {
        entry.lastUsedNanos = System.nanoTime();
        entry.lock.unlock();
      }
    }
  }

  private String askLocked(String key, Entry entry, String userText) {
    AgentSession session = entry.session;
    if (session != null && (!session.isOpen() || isIdle(entry))) {
      session.close();
      entry.session = null;
      session = null;
    }

    boolean reused = session != null;
    if (!reused) {
      session = open();
      entry.session = session;
    }

    try {
      return session.ask(userText, reused ? null : initPayload(), properties.getResponseTimeout());
    } catch (ConnectionLostException e) {
      session.close();
      entry.session = null;
      if (!reused) {
        throw e;
      }
      log.warn("[elevenlabs] reused session lost for key={} ({}); opening a new one", key, e.getMessage());
      return askOnFreshSession(entry, userText);
    } catch (ElevenLabsException e) {
      session.close();
      entry.session = null;
      throw e;
    }
  }

  private String askOnFreshSession(Entry entry, String userText) {
    AgentSession fresh = open();
    entry.session = fresh;
    try {
      return fresh.ask(userText, initPayload(), properties.getResponseTimeout());
    } catch (ElevenLabsException e) {
      fresh.close();
      entry.session = null;
      throw e;
    }
  }

  private boolean isIdle(Entry entry) {
    return System.nanoTime() - entry.lastUsedNanos > properties.getSessionIdleTimeout().toNanos();
  }

  private AgentSession open() {
    URI signedUrl = fetchSignedUrl();
    AgentSession session = new AgentSession(objectMapper);
    try {
      WebSocket ws =
          httpClient
              .newWebSocketBuilder()
              .connectTimeout(Duration.ofSeconds(10))
              .buildAsync(signedUrl, session)
              .get(15, TimeUnit.SECONDS);
      session.attach(ws);
      return session;
    } catch (TimeoutException e) {
      throw new ElevenLabsException("Timed out opening WebSocket");
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new ElevenLabsException("Interrupted while opening WebSocket");
    } catch (ExecutionException e) {
      Throwable cause = e.getCause() != null ? e.getCause() : e;
      throw new ElevenLabsException("WebSocket failure: " + cause.getClass().getSimpleName());
    }
  }

  private synchronized void ensureSweeper() {
    if (sweeper != null) {
      return;
    }
    sweeper =
        Executors.newSingleThreadScheduledExecutor(
            r -> {
              Thread t = new Thread(r, "elevenlabs-session-sweeper");
              t.setDaemon(true);
              return t;
            });
    long periodMs =
        Math.max(50, Math.min(30_000, properties.getSessionIdleTimeout().toMillis() / 4));
    sweeper.scheduleWithFixedDelay(this::sweep, periodMs, periodMs, TimeUnit.MILLISECONDS);
  }

  private void sweep() {
    try {
      for (Map.Entry<String, Entry> item : entries.entrySet()) {
        Entry entry = item.getValue();
        if (!isIdle(entry) || !entry.lock.tryLock()) {
          continue;
        }
        try {
          if (entries.get(item.getKey()) == entry && isIdle(entry)) {
            if (entry.session != null) {
              entry.session.close();
              log.info("[elevenlabs] idle session closed key={}", item.getKey());
            }
            entry.session = null;
            entries.remove(item.getKey(), entry);
          }
        } finally {
          entry.lock.unlock();
        }
      }
    } catch (RuntimeException e) {
      log.error("[elevenlabs] idle sweep failed", e);
    }
  }

  @Override
  public synchronized void close() {
    if (sweeper != null) {
      sweeper.shutdownNow();
    }
    entries.values().forEach(e -> {
      if (e.session != null) {
        e.session.close();
      }
    });
    entries.clear();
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
}
