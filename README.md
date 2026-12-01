# middleware-meta-elevenlabs

PoC middleware between **Meta WhatsApp Cloud API** and ElevenLabs (Cenário A).

**Stack:** Java 21 + Spring Boot.

Progressive phases — this repo currently implements **Phase 1 only**: receive Meta webhooks (verify + inbound text logging). No outbound reply, no ElevenLabs.

> Supersedes the earlier Node/TypeScript Phase 1 attempt ([PR #1](https://github.com/schmogelga/middleware-meta-elevenlabs/pull/1)).

---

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

- Phase 2: echo reply via Graph API  
- Phases 3–5: ElevenLabs agent text round-trip  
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
