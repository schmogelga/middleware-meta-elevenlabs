import assert from "node:assert/strict";
import { describe, it } from "node:test";
import { extractInboundTextMessages } from "./webhook.js";

const textPayload = {
  object: "whatsapp_business_account",
  entry: [
    {
      changes: [
        {
          field: "messages",
          value: {
            metadata: { phone_number_id: "1234567890" },
            contacts: [{ wa_id: "5511999999999" }],
            messages: [
              {
                from: "5511999999999",
                id: "wamid.TEST123",
                timestamp: "1700000000",
                type: "text",
                text: { body: "olá fase 1" },
              },
            ],
          },
        },
      ],
    },
  ],
};

const statusOnlyPayload = {
  object: "whatsapp_business_account",
  entry: [
    {
      changes: [
        {
          field: "messages",
          value: {
            metadata: { phone_number_id: "1234567890" },
            statuses: [{ id: "wamid.OUT", status: "delivered" }],
          },
        },
      ],
    },
  ],
};

describe("extractInboundTextMessages", () => {
  it("extracts from, id, text, phone_number_id", () => {
    const msgs = extractInboundTextMessages(textPayload);
    assert.equal(msgs.length, 1);
    assert.deepEqual(msgs[0], {
      from: "5511999999999",
      id: "wamid.TEST123",
      text: "olá fase 1",
      phoneNumberId: "1234567890",
    });
  });

  it("ignores status-only payloads", () => {
    assert.deepEqual(extractInboundTextMessages(statusOnlyPayload), []);
  });
});
