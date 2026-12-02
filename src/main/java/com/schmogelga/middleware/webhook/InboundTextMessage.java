package com.schmogelga.middleware.webhook;

/** Inbound WhatsApp text message extracted from a Meta webhook payload (Phase 1). */
public record InboundTextMessage(String from, String id, String text, String phoneNumberId) {}
