import express, { type Request, type Response } from "express";
import { config } from "./config.js";
import { isValidMetaSignature } from "./signature.js";
import { extractInboundTextMessages } from "./webhook.js";

const app = express();

// Capture raw body for HMAC validation; also expose parsed JSON when valid.
app.use(
  express.json({
    verify: (req, _res, buf) => {
      (req as Request & { rawBody?: Buffer }).rawBody = buf;
    },
  }),
);

/**
 * GET /webhook — Meta subscription verification
 * Query: hub.mode, hub.verify_token, hub.challenge
 */
app.get("/webhook", (req: Request, res: Response) => {
  const mode = req.query["hub.mode"];
  const token = req.query["hub.verify_token"];
  const challenge = req.query["hub.challenge"];

  if (
    mode === "subscribe" &&
    typeof token === "string" &&
    token === config.metaVerifyToken &&
    typeof challenge === "string"
  ) {
    console.log("[webhook] GET verify OK");
    res.status(200).send(challenge);
    return;
  }

  console.warn("[webhook] GET verify failed", { mode, tokenMatch: token === config.metaVerifyToken });
  res.sendStatus(403);
});

/**
 * POST /webhook — inbound events (messages, statuses)
 * Phase 1: validate signature, log text messages, ack 200. No reply / no ElevenLabs.
 */
app.post("/webhook", (req: Request, res: Response) => {
  const rawBody = (req as Request & { rawBody?: Buffer }).rawBody;
  const signature = req.header("x-hub-signature-256") ?? undefined;

  if (!rawBody || !isValidMetaSignature(rawBody, signature, config.metaAppSecret)) {
    console.warn("[webhook] POST invalid signature");
    res.sendStatus(401);
    return;
  }

  // Ack immediately after signature check — Meta retries on slow/non-200 responses.
  res.sendStatus(200);

  try {
    const messages = extractInboundTextMessages(req.body);
    for (const msg of messages) {
      console.log("[webhook] inbound text", {
        from: msg.from,
        id: msg.id,
        text: msg.text,
        phone_number_id: msg.phoneNumberId,
      });
    }

    if (messages.length === 0) {
      console.log("[webhook] POST acknowledged (no text messages; statuses ignored)");
    }
  } catch (err) {
    console.error("[webhook] failed to parse payload after ack", err);
  }
});

app.get("/health", (_req, res) => {
  res.status(200).json({ ok: true, phase: 1 });
});

app.listen(config.port, () => {
  console.log(`Phase 1 webhook listening on :${config.port}`);
  console.log(`  GET/POST /webhook`);
  console.log(`  GET /health`);
});
