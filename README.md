# middleware-meta-elevenlabs

PoC middleware between **Meta WhatsApp Cloud API** and ElevenLabs (Cenário A).

**Stack:** Java 21 + Spring Boot.

Progressive phases — this repo currently implements **Phase 2**: receive Meta webhooks (verify + inbound text logging), send the text to an ElevenLabs agent and reply to the same number via the Graph API.

> Supersedes the earlier Node/TypeScript Phase 1 attempt ([PR #1](https://github.com/schmogelga/middleware-meta-elevenlabs/pull/1)).

---

## Phase 2 — ElevenLabs agent reply

`POST /webhook` still validates the signature and logs inbound text (unchanged), then — off the request thread — sends the text to the ElevenLabs agent (signed URL + text-only WebSocket, one turn per message) and replies with `POST /{WHATSAPP_PHONE_NUMBER_ID}/messages` (`messaging_product: "whatsapp"`, `Authorization: Bearer $WHATSAPP_ACCESS_TOKEN`). The only override requested is `conversation.text_only`; if the agent config rejects it (close 1008), the client retries once with no override. The agent's greeting is discarded, only the reply to the user message is sent to WhatsApp. ElevenLabs/Graph failures are logged and the webhook still answers **200**.

| Variable | Description |
| --- | --- |
| `WHATSAPP_ACCESS_TOKEN` | Graph API access token (use a System User permanent token for real use) |
| `WHATSAPP_PHONE_NUMBER_ID` | Business phone number ID used in the `/messages` path |
| `ELEVENLABS_API_KEY` | ElevenLabs API key (server-side only) |
| `ELEVENLABS_AGENT_ID` | Agent ID. The agent's own configured first message is used (no override is sent) |

Manual test: send a text from your phone to the Business number → logs show `[webhook] inbound text ...` then `[reply] sent reply ...` → the agent's answer arrives in WhatsApp.

## Phase 1 — Meta webhook receive

### What it does

| Route | Behavior |
| --- | --- |
| `GET /webhook` | Meta subscription verification (`hub.mode`, `hub.verify_token`, `hub.challenge`) |
| `POST /webhook` | Validates `X-Hub-Signature-256`, parses inbound **text** messages, logs `from` / `id` / `text` / `phone_number_id`, responds **200** quickly. Status events are ignored. |
| `GET /health` | Liveness check |

### Prerequisites

- JDK 21+
- Maven 3.9+
- Meta App + WhatsApp Business Account (WABA) with Cloud API
- Number **not** registered as ElevenLabs messaging provider
- Public HTTPS URL for the Callback (ngrok, Cloudflare Tunnel, or cloud deploy)

### Configuration

Copy `.env.example` and set secrets (do not commit `.env`):

| Variable / property | Description |
| --- | --- |
| `META_VERIFY_TOKEN` / `meta.verify-token` | Same string as Meta dashboard Verify token |
| `META_APP_SECRET` / `meta.app-secret` | App Secret (HMAC for `X-Hub-Signature-256`) |
| `PORT` / `server.port` | Listen port (default **8080**) |

### Run locally

```bash
cp .env.example .env
# Edit .env: set META_VERIFY_TOKEN and META_APP_SECRET

set -a && source .env && set +a
./mvnw spring-boot:run
# or, if you have Maven installed:
mvn spring-boot:run
```

Server listens on `http://localhost:8080` (or `PORT`).

Expose HTTPS for Meta:

```bash
# Example with ngrok
ngrok http 8080

# Or Cloudflare Tunnel
cloudflared tunnel --url http://localhost:8080
```

Use the tunnel HTTPS URL + path `/webhook` as the Meta **Callback URL**.

### What Gabriel must configure in the Meta dashboard

1. **App Dashboard** → your app → **WhatsApp** → **Configuration** (or Use cases → Customize → Configuration).
2. **Callback URL:** `https://<your-public-host>/webhook`
3. **Verify token:** same value as `META_VERIFY_TOKEN`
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
   [webhook] inbound text from=... id=... text=... phone_number_id=...
   ```

4. Invalid signature POSTs should get **401** (no processing).
5. Delivery **status** webhooks should be acknowledged with **200** and not logged as inbound text.

### Out of scope (later phases)

- Conversation memory per phone number (each message is currently a separate agent conversation)  
- Phases 6–7: audio  

### Deploy on Render (Docker)

The repo includes a multi-stage `Dockerfile` (Temurin 21 JDK build → JRE run) and optional `render.yaml`.

1. In [Render](https://dashboard.render.com/) → **New** → **Web Service**.
2. Connect this GitHub repo and select branch `main` (or the Phase 1 PR branch while testing).
3. **Language / Runtime:** choose **Docker** (Render builds from the root `Dockerfile`).
4. Set env vars (Dashboard → Environment):
   - `META_VERIFY_TOKEN`
   - `META_APP_SECRET`
5. Deploy. Render injects `PORT`; the container listens on it (default 8080 locally).
6. Meta **Callback URL:** `https://<your-service>.onrender.com/webhook`

Health check path: `/health`. Or apply `render.yaml` as a Blueprint if you prefer infra-as-code.

### Commands

| Command | Description |
| --- | --- |
| `./mvnw spring-boot:run` | Run Phase 1 webhook |
| `./mvnw test` | Unit + MockMvc tests (signature, payload, routes) |
| `./mvnw -DskipTests package` | Build executable JAR under `target/` |
| `docker build -t middleware-meta-elevenlabs .` | Build the Render-ready image |
| `docker run --rm -p 8080:8080 -e META_VERIFY_TOKEN=... -e META_APP_SECRET=... middleware-meta-elevenlabs` | Run the image locally |
