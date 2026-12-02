package com.schmogelga.middleware.whatsapp;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.schmogelga.middleware.config.WhatsAppProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class GraphApiWhatsAppSenderTest {

  private MockRestServiceServer server;
  private GraphApiWhatsAppSender sender;

  @BeforeEach
  void setUp() {
    WhatsAppProperties props = new WhatsAppProperties();
    props.setAccessToken("test-token");
    props.setPhoneNumberId("999");
    RestClient.Builder builder = RestClient.builder();
    server = MockRestServiceServer.bindTo(builder).build();
    sender = new GraphApiWhatsAppSender(props, builder);
  }

  @Test
  void postsTextMessageToPhoneNumberEndpoint() {
    server
        .expect(requestTo("https://graph.facebook.com/v21.0/999/messages"))
        .andExpect(method(HttpMethod.POST))
        .andExpect(header("Authorization", "Bearer test-token"))
        .andExpect(jsonPath("$.messaging_product").value("whatsapp"))
        .andExpect(jsonPath("$.to").value("5511999999999"))
        .andExpect(jsonPath("$.type").value("text"))
        .andExpect(jsonPath("$.text.body").value("olá"))
        .andRespond(withSuccess("{\"messages\":[{\"id\":\"wamid.X\"}]}", MediaType.APPLICATION_JSON));

    sender.sendText("5511999999999", "olá");

    server.verify();
  }

  @Test
  void wrapsGraphErrorsWithoutLeakingToken() {
    server
        .expect(requestTo("https://graph.facebook.com/v21.0/999/messages"))
        .andRespond(
            withStatus(HttpStatus.UNAUTHORIZED)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"error\":{\"message\":\"Invalid OAuth access token\"}}"));

    assertThatThrownBy(() -> sender.sendText("5511999999999", "olá"))
        .isInstanceOf(WhatsAppSendException.class)
        .hasMessageContaining("401")
        .hasMessageNotContaining("test-token");
  }

  @Test
  void failsWhenNotConfigured() {
    GraphApiWhatsAppSender unconfigured =
        new GraphApiWhatsAppSender(new WhatsAppProperties(), RestClient.builder());

    assertThatThrownBy(() -> unconfigured.sendText("1", "x"))
        .isInstanceOf(WhatsAppSendException.class);
  }
}
