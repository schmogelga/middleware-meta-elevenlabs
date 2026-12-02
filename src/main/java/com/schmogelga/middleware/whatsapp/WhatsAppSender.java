package com.schmogelga.middleware.whatsapp;

public interface WhatsAppSender {

  void sendText(String to, String text);
}
