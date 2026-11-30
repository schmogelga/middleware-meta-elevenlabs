/**
 * Minimal Meta WhatsApp Cloud API webhook payload shapes (Phase 1).
 * See: https://developers.facebook.com/documentation/business-messaging/whatsapp/webhooks/reference/messages/
 */

export type InboundTextMessage = {
  from: string;
  id: string;
  text: string;
  phoneNumberId: string;
};

type WhatsAppChangeValue = {
  metadata?: { phone_number_id?: string };
  messages?: Array<{
    from?: string;
    id?: string;
    type?: string;
    text?: { body?: string };
  }>;
  statuses?: unknown[];
};

type WebhookBody = {
  object?: string;
  entry?: Array<{
    changes?: Array<{
      field?: string;
      value?: WhatsAppChangeValue;
    }>;
  }>;
};

/** Extract inbound text messages; ignore statuses and non-text types. */
export function extractInboundTextMessages(
  body: unknown,
): InboundTextMessage[] {
  const payload = body as WebhookBody;
  const results: InboundTextMessage[] = [];

  for (const entry of payload.entry ?? []) {
    for (const change of entry.changes ?? []) {
      const value = change.value;
      if (!value) continue;

      // Status delivery receipts — ignore for Phase 1
      if (value.statuses?.length && !value.messages?.length) {
        continue;
      }

      const phoneNumberId = value.metadata?.phone_number_id ?? "";

      for (const message of value.messages ?? []) {
        if (message.type !== "text") continue;
        const text = message.text?.body;
        if (!message.from || !message.id || text == null) continue;

        results.push({
          from: message.from,
          id: message.id,
          text,
          phoneNumberId,
        });
      }
    }
  }

  return results;
}
