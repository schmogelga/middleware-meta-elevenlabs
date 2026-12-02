package com.schmogelga.middleware.reply;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.schmogelga.middleware.elevenlabs.ElevenLabsAgentClient;
import com.schmogelga.middleware.elevenlabs.ElevenLabsException;
import com.schmogelga.middleware.webhook.InboundTextMessage;
import com.schmogelga.middleware.whatsapp.WhatsAppSendException;
import com.schmogelga.middleware.whatsapp.WhatsAppSender;
import org.junit.jupiter.api.Test;

class ReplyServiceTest {

  private final ElevenLabsAgentClient agent = mock(ElevenLabsAgentClient.class);
  private final WhatsAppSender sender = mock(WhatsAppSender.class);
  private final ReplyService service = new ReplyService(agent, sender);
  private final InboundTextMessage msg =
      new InboundTextMessage("5511999999999", "wamid.1", "oi", "123");

  @Test
  void sendsAgentAnswerToSameNumber() {
    when(agent.ask("5511999999999", "oi")).thenReturn("olá, tudo bem?");

    service.handle(msg);

    verify(sender).sendText("5511999999999", "olá, tudo bem?");
  }

  @Test
  void elevenLabsFailureIsSwallowedAndNothingIsSent() {
    when(agent.ask("5511999999999", "oi")).thenThrow(new ElevenLabsException("boom"));

    assertThatCode(() -> service.handle(msg)).doesNotThrowAnyException();
    verify(sender, never()).sendText(any(), any());
  }

  @Test
  void graphApiFailureIsSwallowed() {
    when(agent.ask("5511999999999", "oi")).thenReturn("resposta");
    org.mockito.Mockito.doThrow(new WhatsAppSendException("401"))
        .when(sender)
        .sendText("5511999999999", "resposta");

    assertThatCode(() -> service.handle(msg)).doesNotThrowAnyException();
  }
}
