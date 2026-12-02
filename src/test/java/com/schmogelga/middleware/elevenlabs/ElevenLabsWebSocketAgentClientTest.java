package com.schmogelga.middleware.elevenlabs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.schmogelga.middleware.config.ElevenLabsProperties;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;
import okhttp3.mockwebserver.Dispatcher;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ElevenLabsWebSocketAgentClientTest {

  /** Server-side behaviour for one user_message on one connection. */
  interface Handler {
    void onUserMessage(WebSocket ws, String text, int connection, int messageIndex);
  }

  private static final String BARE_INIT = "{\"type\":\"conversation_initiation_client_data\"}";

  private final ObjectMapper mapper = new ObjectMapper();
  private final List<ElevenLabsWebSocketAgentClient> clients = new ArrayList<>();
  private final List<String> clientMessages = new CopyOnWriteArrayList<>();
  private final List<CountDownLatch> serverClosed = new CopyOnWriteArrayList<>();
  private final AtomicInteger connections = new AtomicInteger();
  private final AtomicInteger signedUrlRequests = new AtomicInteger();
  private final AtomicInteger eventIds = new AtomicInteger(1);
  private volatile int signedUrlStatus = 200;
  private volatile boolean rejectInit;
  private volatile Handler handler = (ws, text, c, i) -> reply(ws, "r:" + text);
  private volatile WebSocket lastServerSocket;
  private MockWebServer server;
  private ElevenLabsProperties props;

  @BeforeEach
  void setUp() throws Exception {
    server = new MockWebServer();
    server.setDispatcher(
        new Dispatcher() {
          @Override
          public MockResponse dispatch(RecordedRequest request) {
            if (request.getPath().startsWith("/v1/convai/conversation/get-signed-url")) {
              signedUrlRequests.incrementAndGet();
              if (signedUrlStatus != 200) {
                return new MockResponse().setResponseCode(signedUrlStatus).setBody("{\"detail\":\"invalid key\"}");
              }
              String wsUrl =
                  server
                      .url("/v1/convai/conversation?agent_id=agent_123&token=t")
                      .toString()
                      .replaceFirst("^http", "ws");
              return new MockResponse()
                  .setHeader("Content-Type", "application/json")
                  .setBody("{\"signed_url\":\"" + wsUrl + "\"}");
            }
            int connection = connections.getAndIncrement();
            serverClosed.add(new CountDownLatch(1));
            return new MockResponse().withWebSocketUpgrade(serverListener(connection));
          }
        });
    server.start();
    props = new ElevenLabsProperties();
    props.setApiKey("test-api-key");
    props.setAgentId("agent_123");
    props.setBaseUrl(server.url("/").toString().replaceAll("/$", ""));
    props.setResponseTimeout(Duration.ofSeconds(5));
  }

  @AfterEach
  void tearDown() throws Exception {
    clients.forEach(ElevenLabsWebSocketAgentClient::close);
    Thread.sleep(100);
    try {
      server.shutdown();
    } catch (IOException ignored) {
      // lingering mock sockets are irrelevant to the assertions
    }
  }

  private ElevenLabsWebSocketAgentClient newClient() {
    ElevenLabsWebSocketAgentClient client = new ElevenLabsWebSocketAgentClient(props, mapper);
    clients.add(client);
    return client;
  }

  private WebSocketListener serverListener(int connection) {
    AtomicInteger messageIndex = new AtomicInteger();
    return new WebSocketListener() {
      @Override
      public void onOpen(WebSocket ws, Response response) {
        lastServerSocket = ws;
      }

      @Override
      public void onMessage(WebSocket ws, String text) {
        clientMessages.add(text);
        try {
          JsonNode node = mapper.readTree(text);
          String type = node.path("type").asText();
          if ("conversation_initiation_client_data".equals(type) && rejectInit) {
            ws.close(1008, "Override for field 'text_only' is not allowed by config.");
          } else if ("user_message".equals(type)) {
            handler.onUserMessage(ws, node.path("text").asText(), connection, messageIndex.getAndIncrement());
          }
        } catch (IOException e) {
          throw new IllegalStateException(e);
        }
      }

      @Override
      public void onClosing(WebSocket ws, int code, String reason) {
        serverClosed.get(connection).countDown();
        ws.close(code, reason);
      }

      @Override
      public void onFailure(WebSocket ws, Throwable t, Response response) {
        serverClosed.get(connection).countDown();
      }
    };
  }

  private void reply(WebSocket ws, String text) {
    reply(ws, eventIds.incrementAndGet(), text);
  }

  private static void reply(WebSocket ws, int eventId, String text) {
    ws.send(
        "{\"type\":\"agent_response\",\"agent_response_event\":{\"agent_response\":\""
            + text
            + "\",\"event_id\":"
            + eventId
            + "}}");
  }

  private List<String> userTexts() throws Exception {
    List<String> texts = new ArrayList<>();
    for (String raw : clientMessages) {
      JsonNode node = mapper.readTree(raw);
      if ("user_message".equals(node.path("type").asText())) {
        texts.add(node.path("text").asText());
      }
    }
    return texts;
  }

  @Test
  void firstMessageSendsBareInitThenUserMessage() throws Exception {
    handler =
        (ws, text, c, i) -> {
          ws.send("{\"type\":\"ping\",\"ping_event\":{\"event_id\":7}}");
          reply(ws, "Olá, posso ajudar?");
        };

    String answer = newClient().ask("5511", "oi");

    assertThat(answer).isEqualTo("Olá, posso ajudar?");
    assertThat(signedUrlRequests.get()).isEqualTo(1);
    assertThat(clientMessages.get(0)).isEqualTo(BARE_INIT);
    assertThat(mapper.readTree(clientMessages.get(1)).path("text").asText()).isEqualTo("oi");
    Thread.sleep(100);
    JsonNode pong = mapper.readTree(clientMessages.get(2));
    assertThat(pong.path("type").asText()).isEqualTo("pong");
    assertThat(pong.path("event_id").asInt()).isEqualTo(7);
  }

  @Test
  void signedUrlRequestCarriesApiKeyAndAgentId() throws Exception {
    newClient().ask("5511", "oi");

    RecordedRequest request = server.takeRequest(1, TimeUnit.SECONDS);
    assertThat(request.getPath())
        .isEqualTo("/v1/convai/conversation/get-signed-url?agent_id=agent_123");
    assertThat(request.getHeader("xi-api-key")).isEqualTo("test-api-key");
  }

  @Test
  void textOnlyEnabledAddsOnlyTextOnlyOverride() throws Exception {
    props.setTextOnly(true);

    newClient().ask("5511", "oi");

    assertThat(clientMessages.get(0))
        .isEqualTo(
            "{\"type\":\"conversation_initiation_client_data\",\"conversation_config_override\":{\"conversation\":{\"text_only\":true}}}");
  }

  @Test
  void sameNumberReusesSessionAndSendsOnlyUserMessageAfterTheFirst() throws Exception {
    ElevenLabsWebSocketAgentClient client = newClient();

    assertThat(client.ask("5511", "um")).isEqualTo("r:um");
    assertThat(client.ask("5511", "dois")).isEqualTo("r:dois");
    assertThat(client.ask("5511", "tres")).isEqualTo("r:tres");

    assertThat(connections.get()).isEqualTo(1);
    assertThat(signedUrlRequests.get()).isEqualTo(1);
    assertThat(clientMessages).hasSize(4);
    assertThat(clientMessages.get(0)).isEqualTo(BARE_INIT);
    assertThat(userTexts()).containsExactly("um", "dois", "tres");
    assertThat(clientMessages.stream().filter(m -> m.contains("conversation_initiation")).count())
        .isEqualTo(1);
  }

  @Test
  void differentNumbersGetTheirOwnSessions() {
    ElevenLabsWebSocketAgentClient client = newClient();

    client.ask("5511", "a");
    client.ask("5522", "b");
    client.ask("5511", "c");

    assertThat(connections.get()).isEqualTo(2);
  }

  @Test
  void concurrentMessagesOfTheSameNumberAreSentOneAtATimeInOrder() throws Exception {
    handler =
        (ws, text, c, i) -> {
          sleep(150);
          reply(ws, "r:" + text);
        };
    ElevenLabsWebSocketAgentClient client = newClient();

    CompletableFuture<String> first = CompletableFuture.supplyAsync(() -> client.ask("5511", "t1"));
    Thread.sleep(50);
    CompletableFuture<String> second = CompletableFuture.supplyAsync(() -> client.ask("5511", "t2"));

    assertThat(first.get(5, TimeUnit.SECONDS)).isEqualTo("r:t1");
    assertThat(second.get(5, TimeUnit.SECONDS)).isEqualTo("r:t2");
    assertThat(userTexts()).containsExactly("t1", "t2");
    assertThat(connections.get()).isEqualTo(1);
  }

  @Test
  void pingBetweenTurnsIsAnswered() throws Exception {
    newClient().ask("5511", "oi");
    int before = clientMessages.size();

    lastServerSocket.send("{\"type\":\"ping\",\"ping_event\":{\"event_id\":9}}");

    long deadline = System.currentTimeMillis() + 2000;
    while (clientMessages.size() == before && System.currentTimeMillis() < deadline) {
      Thread.sleep(20);
    }
    JsonNode pong = mapper.readTree(clientMessages.get(before));
    assertThat(pong.path("type").asText()).isEqualTo("pong");
    assertThat(pong.path("event_id").asInt()).isEqualTo(9);
  }

  @Test
  void audioStaleAndLeftoverEventsAreNotReturnedAsTheCurrentAnswer() throws Exception {
    handler =
        (ws, text, c, i) -> {
          if (i == 0) {
            ws.send("{\"type\":\"audio\",\"audio_event\":{\"audio_base_64\":\"AAAA\",\"event_id\":2}}");
            reply(ws, 2, "a1");
            reply(ws, 3, "a1-leftover");
          } else {
            reply(ws, 3, "stale");
            ws.send("{\"type\":\"audio\",\"audio_event\":{\"audio_base_64\":\"BBBB\",\"event_id\":4}}");
            reply(ws, 5, "r2");
          }
        };
    ElevenLabsWebSocketAgentClient client = newClient();

    assertThat(client.ask("5511", "q1")).isEqualTo("a1");
    Thread.sleep(200);
    assertThat(client.ask("5511", "q2")).isEqualTo("r2");
  }

  @Test
  void reopensSessionTransparentlyAfterDropBetweenTurns() throws Exception {
    handler =
        (ws, text, c, i) -> {
          reply(ws, "c" + c + ":" + text);
          if (c == 0) {
            ws.close(1001, "going away");
          }
        };
    ElevenLabsWebSocketAgentClient client = newClient();

    assertThat(client.ask("5511", "um")).isEqualTo("c0:um");
    Thread.sleep(200);
    assertThat(client.ask("5511", "dois")).isEqualTo("c1:dois");

    assertThat(connections.get()).isEqualTo(2);
  }

  @Test
  void reopensOnceWhenReusedSocketDiesDuringTheTurn() {
    handler =
        (ws, text, c, i) -> {
          if (c == 0 && i == 1) {
            ws.close(1011, "crash");
          } else {
            reply(ws, "c" + c + ":" + text);
          }
        };
    ElevenLabsWebSocketAgentClient client = newClient();

    assertThat(client.ask("5511", "um")).isEqualTo("c0:um");
    assertThat(client.ask("5511", "dois")).isEqualTo("c1:dois");

    assertThat(connections.get()).isEqualTo(2);
  }

  @Test
  void doesNotReopenMoreThanOncePerMessage() {
    handler =
        (ws, text, c, i) -> {
          if (c == 0 && i == 0) {
            reply(ws, "ok");
          } else {
            ws.close(1011, "crash");
          }
        };
    ElevenLabsWebSocketAgentClient client = newClient();
    client.ask("5511", "um");

    assertThatThrownBy(() -> client.ask("5511", "dois"))
        .isInstanceOf(ConnectionLostException.class)
        .hasMessageContaining("1011");

    assertThat(connections.get()).isEqualTo(2);
  }

  @Test
  void failureOnAFreshSessionIsNotRetried() {
    handler = (ws, text, c, i) -> ws.close(1011, "crash");

    assertThatThrownBy(() -> newClient().ask("5511", "oi"))
        .isInstanceOf(ConnectionLostException.class);

    assertThat(connections.get()).isEqualTo(1);
  }

  @Test
  void rejectedInitIsReportedAndSessionIsNotReopened() {
    props.setTextOnly(true);
    rejectInit = true;

    assertThatThrownBy(() -> newClient().ask("5511", "oi"))
        .isInstanceOf(ElevenLabsException.class)
        .hasMessageContaining("1008")
        .hasMessageContaining("Override");

    assertThat(connections.get()).isEqualTo(1);
  }

  @Test
  void idleSessionIsClosedAndNextMessageOpensANewOne() throws Exception {
    props.setSessionIdleTimeout(Duration.ofMillis(300));
    ElevenLabsWebSocketAgentClient client = newClient();

    client.ask("5511", "um");
    assertThat(serverClosed.get(0).await(3, TimeUnit.SECONDS)).isTrue();
    assertThat(client.ask("5511", "dois")).isEqualTo("r:dois");

    assertThat(connections.get()).isEqualTo(2);
    assertThat(clientMessages.stream().filter(m -> m.contains("conversation_initiation")).count())
        .isEqualTo(2);
  }

  @Test
  void activeSessionIsNotClosedWhileUsedWithinTheIdleTimeout() throws Exception {
    props.setSessionIdleTimeout(Duration.ofMillis(600));
    ElevenLabsWebSocketAgentClient client = newClient();

    for (int i = 0; i < 4; i++) {
      client.ask("5511", "m" + i);
      Thread.sleep(250);
    }

    assertThat(connections.get()).isEqualTo(1);
  }

  @Test
  void turnTimeoutDiscardsTheSessionSoLateAnswersCannotLeakIntoTheNextTurn() {
    props.setResponseTimeout(Duration.ofMillis(400));
    handler =
        (ws, text, c, i) -> {
          if (c != 0) {
            reply(ws, "c" + c + ":" + text);
          }
        };
    ElevenLabsWebSocketAgentClient client = newClient();

    assertThatThrownBy(() -> client.ask("5511", "um"))
        .isInstanceOf(ElevenLabsException.class)
        .hasMessageContaining("Timed out");
    assertThat(client.ask("5511", "dois")).isEqualTo("c1:dois");

    assertThat(connections.get()).isEqualTo(2);
  }

  @Test
  void failsWhenSignedUrlRequestIsRejected() {
    signedUrlStatus = 401;

    assertThatThrownBy(() -> newClient().ask("5511", "oi"))
        .isInstanceOf(ElevenLabsException.class)
        .hasMessageContaining("401")
        .hasMessageNotContaining("test-api-key");
  }

  @Test
  void failsWhenNotConfigured() {
    assertThatThrownBy(
            () -> new ElevenLabsWebSocketAgentClient(new ElevenLabsProperties(), mapper).ask("5511", "oi"))
        .isInstanceOf(ElevenLabsException.class);
  }

  private static void sleep(long ms) {
    try {
      Thread.sleep(ms);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }
}
