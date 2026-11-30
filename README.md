# middleware-meta-elevenlabs

PoC middleware between **Meta WhatsApp Cloud API** and ElevenLabs (Cenário A).

Progressive phases — this repo currently implements **Phase 1 only**: receive Meta webhooks (verify + inbound text logging). No outbound reply, no ElevenLabs.

---

## Phase 1 — Meta webhook receive

### What it does

| Route | Behavior |
| --- | --- |
| `GET /webhook` | Meta subscription verification (`hub.mode`, `hub.verify_token`, `hub.challenge`) |
| `POST /webhook` | Validates `X-Hub-Signature-256`, parses inbound **text** messages, logs `from` / `id` / `text` / `phone_number_id`, responds **200** quickly. Status events are ignored. |
| `GET /health` | Liveness check |

### Prerequisites

- Node.js 20+
- Meta App + WhatsApp Business Account (WABA) with Cloud API
- Number **not** registered as ElevenLabs messaging provider
- Public HTTPS URL for the Callback (ngrok, Cloudflare Tunnel, or cloud deploy)

### Run locally

```bash
cp .env.example .env
# Edit .env: set META_VERIFY_TOKEN and META_APP_SECRET

npm install
npm run dev
```

Server listens on `http://localhost:3000` (or `PORT`).

Expose HTTPS for Meta:

```bash
# Example with ngrok
ngrok http 3000

# Or Cloudflare Tunnel
cloudflared tunnel --url http://localhost:3000
```

Use the tunnel HTTPS URL + path `/webhook` as the Meta **Callback URL**.

### What Gabriel must configure in the Meta dashboard

1. **App Dashboard** → your app → **WhatsApp** → **Configuration** (or Use cases → Customize → Configuration).
2. **Callback URL:** `https://<your-public-host>/webhook`
3. **Verify token:** same value as `META_VERIFY_TOKEN` in `.env`
4. Click **Verify and save** — Meta sends `GET /webhook`; the service must return `hub.challenge`.
5. Subscribe the webhook to the **`messages`** field (and related fields as shown in the dashboard).
6. Confirm **App Secret** in App settings → Basic matches `META_APP_SECRET`.
7. Ensure the WABA phone number is attached to this app / Cloud API (not ElevenLabs native channel).

Official refs: [Create a webhook endpoint](https://developers.facebook.com/documentation/business-messaging/whatsapp/webhooks/create-webhook-endpoint), [Webhooks for WABA](https://developers.facebook.com/docs/graph-api/webhooks/getting-started/webhooks-for-whatsapp/).

### Test steps (Phase 1)

1. Start the server + tunnel; complete Verify and save in Meta (GET must succeed).
2. From a personal WhatsApp, send a **text** message to the Business number.
3. In the server logs, expect a line like:

   ```text
   [webhook] inbound text { from: '...', id: '...', text: '...', phone_number_id: '...' }
   ```

4. Invalid signature POSTs should get **401** (no processing).
5. Delivery **status** webhooks should be acknowledged with **200** and not logged as inbound text.

### Out of scope (later phases)

- Phase 2: echo reply via Graph API  
- Phases 3–5: ElevenLabs agent text round-trip  
- Phases 6–7: audio  

### Scripts

| Command | Description |
| --- | --- |
| `npm run dev` | Run with `tsx` (hot reload via watch) |
| `npm run build` | Compile TypeScript to `dist/` |
| `npm start` | Run compiled `dist/index.js` |
| `npm test` | Smoke tests (signature + payload parse) |
