package com.schmogelga.middleware.whatsapp;

import com.schmogelga.middleware.config.WhatsAppProperties;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

/** Sends text messages via POST /{phone-number-id}/messages on the Meta Graph API. */
@Component
public class GraphApiWhatsAppSender implements WhatsAppSender {

  private final WhatsAppProperties properties;
  private final RestClient restClient;

  public GraphApiWhatsAppSender(WhatsAppProperties properties, RestClient.Builder builder) {
    this.properties = properties;
    this.restClient = builder.baseUrl(properties.getGraphBaseUrl()).build();
  }

  @Override
  public void sendText(String to, String text) {
    if (!properties.isConfigured()) {
      throw new WhatsAppSendException(
          "WHATSAPP_ACCESS_TOKEN / WHATSAPP_PHONE_NUMBER_ID not configured");
    }

    Map<String, Object> payload = new LinkedHashMap<>();
    payload.put("messaging_product", "whatsapp");
    payload.put("to", to);
    payload.put("type", "text");
    payload.put("text", Map.of("body", text));

    try {
      restClient
          .post()
          .uri("/{version}/{phoneNumberId}/messages", properties.getGraphApiVersion(), properties.getPhoneNumberId())
          .header(HttpHeaders.AUTHORIZATION, "Bearer " + properties.getAccessToken())
          .contentType(MediaType.APPLICATION_JSON)
          .body(payload)
          .retrieve()
          .toBodilessEntity();
    } catch (RestClientResponseException e) {
      throw new WhatsAppSendException(
          "Graph API responded " + e.getStatusCode().value() + ": " + e.getResponseBodyAsString());
    } catch (RuntimeException e) {
      throw new WhatsAppSendException("Graph API request failed: " + e.getClass().getSimpleName(), e);
    }
  }
}
