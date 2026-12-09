# bombus-v2

Bee hive (meliponário / colmeia) management backend. Kotlin + Spring Boot 3.4, Java 21, Maven, PostgreSQL + Flyway.

## What it does

- **WhatsApp bot (pt-BR).** Twilio posts inbound messages to `POST /v1/whatsapp/webhook`; an OpenAI tool-calling agent
  answers as plain text (TwiML). Linked users can count hives (by species/status), list which hives match, see a hive's
  detail and visit history, register a hive, record a visit/status (including marking `perdida` or `vendida`), attach a
  WhatsApp location pin, release the code of a lost/sold hive, and delete a registration after confirmation. Full tool
  list and rules: [docs/domain.md](docs/domain.md).
- **Map API.** `GET /v1/meliponarios/{id}` returns a meliponário snapshot for a separate frontend (farm name, address,
  `updatedAt`, and hives with code, lat/lng, status, `addedAt`, `lastInspection`, `notes`).
  - Auth is interim: send the caller's `usuario.id` in the `X-User-Id` header (401 if missing/invalid). Access is
    gated by `meliponario_membro`; unknown yard or non-member returns 404. There is no JWT yet.
  - CORS allows `GET`/`OPTIONS` with headers `X-User-Id`, `Accept`, `Content-Type` from `http://localhost:5173`,
    `http://localhost:3000`, and `https://bombus-frontend.onrender.com` (no credentials). The webhook is not CORS-enabled.
  - Swagger UI: `/swagger-ui.html`, OpenAPI JSON: `/v1/api-docs`. `GET /health` is open; everything else is denied.

## Local development

### Prerequisites

- Java 21, Maven
- Docker (for Postgres)
- [ngrok](https://ngrok.com/) (for exposing the local webhook to Twilio)
- A Twilio account with the WhatsApp Sandbox enabled

Copy `.env.example` to `.env` (or create `.env` from the template in the repo docs) and set at least:

- `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` — local Postgres connection
- `FLYWAY_ENABLED=true` — Flyway creates the schema on app startup (required for a fresh database)
- `TWILIO_AUTH_TOKEN` — Twilio account auth token (used for webhook signature validation)
- `TWILIO_PUBLIC_BASE_URL` — full ngrok `https://…ngrok-free.app` URL (update whenever ngrok restarts)
- `OPENAI_API_KEY` — required to start the app (the agent calls OpenAI). Optional: `OPENAI_MODEL` (default `gpt-4o-mini`),
  `OPENAI_BASE_URL`, `OPENAI_TIMEOUT` (default `10s`)

### Start Postgres

```bash
docker compose -f docker/docker-compose.yml up -d
```

### Manual test: WhatsApp webhook (customer identity)

The webhook resolves the sender's phone number to a linked customer. Unlinked numbers get a fixed pt-BR message; linked users are handled by the OpenAI agent (needs `OPENAI_API_KEY`). End-to-end testing uses the Twilio WhatsApp Sandbox and ngrok.

**Order matters:** Flyway runs when the Spring Boot app starts. A fresh Postgres container has no tables until then — do not seed data before the app has booted at least once.

#### 1. Start the app (creates the schema)

```bash
mvn spring-boot:run -Dspring-boot.run.profiles=dev
```

Confirm Flyway applied migrations in the logs, e.g.:

```
Migrating schema "public" to version "1 - baseline"
Migrating schema "public" to version "2 - reference data"
…
Migrating schema "public" to version "9 - localizacao clear event"
```

Webhook path: `POST /v1/whatsapp/webhook`  
Full public URL: `{TWILIO_PUBLIC_BASE_URL}/v1/whatsapp/webhook`

#### 2. Verify tables exist

```bash
docker exec bombus-postgres psql -U bombus_usr -d bombus -c "\dt"
```

You should see `usuario`, `usuario_whatsapp`, `colmeia`, and the other baseline tables.

#### 3. Seed a known customer

The lookup matches `usuario_whatsapp.phone_number` exactly in E.164 with a leading `+`. Use the WhatsApp number you will message from (after joining the sandbox):

```bash
docker exec -it bombus-postgres psql -U bombus_usr -d bombus -c \
"INSERT INTO usuario (id, nome) VALUES (1, 'Seu Nome');
 INSERT INTO usuario_whatsapp (usuario_id, phone_number, display_name)
 VALUES (1, '+55XXXXXXXXXXX', 'Seu Nome');"
```

Replace `+55XXXXXXXXXXX` with your number. Omit this step (or use a different number) to test the "not linked" reply.

#### 4. Expose the app with ngrok

```bash
ngrok http 8080
```

Set `TWILIO_PUBLIC_BASE_URL` in `.env` to the full `https://….ngrok-free.app` URL (no trailing slash). Restart the app if you change it — the value must match exactly what Twilio calls, or signature validation returns 403.

#### 5. Configure the Twilio Sandbox

In Twilio Console → Messaging → Try it out → WhatsApp Sandbox → Sandbox settings:

- **When a message comes in:** `https://<your-ngrok-subdomain>.ngrok-free.app/v1/whatsapp/webhook`
- **Method:** `POST`

#### 6. Send a message

From WhatsApp, send `join <your-sandbox-code>` to the sandbox number (e.g. `+14155238886`), then send any message.

**Expected replies**

| Scenario | Reply |
|----------|--------|
| Seeded number, first message such as `oi` or `ajuda` | An agent-written pt-BR greeting with a one- or two-sentence overview of what the bot can do (the reply is model-generated, so wording varies) |
| Seeded number, e.g. `quantas colmeias eu tenho?` | An agent-written pt-BR answer based on tool results (for a user with no hives, expect a count of 0) |
| Seeded number, agent failure (OpenAI error/timeout, blank reply, too many tool rounds) | `Desculpe, não consegui processar sua mensagem agora. Posso detalhar uma colmeia, ver histórico de visitas, cadastrar, registrar visita, marcar perdida ou vendida, excluir e contar suas colmeias.` |
| Unknown number | `Não encontrei uma conta vinculada a este número. Por favor, entre em contato com o suporte.` |

To create hives for a seeded user you also need a meliponário and a membership row (`meliponario` + `meliponario_membro`); the bot does not create them. Example (user id 1 from step 3):

```bash
docker exec -it bombus-postgres psql -U bombus_usr -d bombus -c \
"INSERT INTO meliponario (id, name, address, owner_id) VALUES (1, 'Meu Meliponário', 'Estrada do Mel 123', 1);
 INSERT INTO meliponario_membro (usuario_id, meliponario_id) VALUES (1, 1);"
```

See [docs/data-model.md](docs/data-model.md).

#### Troubleshooting

| Symptom | Likely cause |
|---------|----------------|
| `relation "usuario" does not exist` when seeding | Schema not created yet — start the app first (step 1), then seed (step 3). |
| HTTP 403 from webhook | `TWILIO_PUBLIC_BASE_URL` or `TWILIO_AUTH_TOKEN` does not match Twilio — check ngrok URL (full host, `https`, no trailing slash) and auth token. Inspect requests at `http://127.0.0.1:4040`. |
| Always "not linked" | `phone_number` in DB does not exactly match Twilio's `From` after stripping `whatsapp:` — must be E.164 with `+`. |
| App won't start | Empty DB with `FLYWAY_ENABLED=false` and `ddl-auto=validate` — enable Flyway or apply migrations another way. |

Quick sanity check without WhatsApp: `curl -X POST http://localhost:8080/v1/whatsapp/webhook` (unsigned) should return 403 (missing signature; only POST is mapped, so a GET would not reach the check), confirming the endpoint is up.

**Note:** `docker compose down -v` wipes the database; boot the app again and re-seed before retesting.

## Release notes

- V10 (phone-only accounts) drops `usuario.email`, `usuario.password_hash` and `usuario_whatsapp.active` irreversibly, and deletes inactive WhatsApp links. Back up prod, and before deploying run `SELECT count(*) FROM usuario_whatsapp WHERE active = false` to see how many links will be removed.
- `meliponario.address` is nullable since V10, so the map snapshot `address` may be `null`: the map frontend must accept `address: null`.

## Code structure

Agreed layout (decided 2026-12-05; migration plan: [docs/planning/package-layout-restructure.txt](docs/planning/package-layout-restructure.txt)).
**Feature-first at the top, layer-first inside each bounded context:**

```
com.bombus
├── colmeia/                     # hives, status history, location, codes, counts, meliponário map
│   ├── domain/
│   ├── application/             # use cases (+ port/inbound, port/outbound)
│   └── adapter/{inbound/web, outbound/persistence}
├── chatbot/                     # WhatsApp conversation, OpenAI agent + tools
│   ├── domain/
│   ├── application/             # use cases (+ port/inbound, port/outbound)
│   └── adapter/{inbound/web (Twilio webhook, signature validator), outbound/persistence, outbound/external}
├── shared/adapter/inbound/web/  # truly cross-cutting adapters only (health); no domain logic, no context types
└── config/                      # composition root: application class, Spring wiring, security, @ConfigurationProperties
```

Rules:

- One tree per bounded context. A context may depend on another only through that context's
  `application/port/inbound` and `domain` types (today: `chatbot → colmeia`; `colmeia` never depends on `chatbot`).
- Context-owned web code (controllers, `@RestControllerAdvice` exception mappings) lives in that context's
  `adapter/inbound/web`. Only code with no context owner goes in `shared/`. Security and wiring stay in `config/`.
- Layer and context rules are enforced by an architecture test in `mvn test`. Full rule text is in
  [.cursor/rules/hexagonal-arch.mdc](.cursor/rules/hexagonal-arch.mdc).

Why not layer-first (`com.bombus.{domain,application,adapter}.<context>`): the code is written mostly by AI agents.
With feature-first, one task is one subtree, so an agent can find the whole feature with one search and is less
likely to miss a file. Diffs stay local, which makes review easier. A cross-context import is visibly a boundary
crossing. It is also a ~6-file move instead of ~130. Layer-first is better at keeping patterns consistent and
making duplicates visible; the architecture test and the reviewer's duplication check cover that instead.

## Running tests

```bash
mvn test                                   # all tests
mvn test -Dtest=CountColmeiasServiceTest   # one class
```

Integration tests (`*IntegrationTest`) use Testcontainers with PostgreSQL, so Docker must be running. Unit tests fake
outbound ports and need no Docker. Tests set a dummy `openai.api-key` and fake the AI port or stub the endpoint, so no real OpenAI key is needed.

## Automated verification

To prove HTTP behavior end-to-end (a disposable instance on `127.0.0.1:18080` with signed Twilio webhooks and captured
evidence), use the `verify-bombus` skill: [.cursor/skills/verify-bombus/SKILL.md](.cursor/skills/verify-bombus/SKILL.md).

## Docs

- [docs/domain.md](docs/domain.md) — domain glossary, status lifecycle, code/location/membership rules, bot tools and reply style
- [docs/data-model.md](docs/data-model.md) — current schema after all migrations, ER diagram
- [docs/planning/README.md](docs/planning/README.md) — index of plans/epics/deliverables and what shipped
- [docs/open-issues.md](docs/open-issues.md) — kept review findings and deferred work
