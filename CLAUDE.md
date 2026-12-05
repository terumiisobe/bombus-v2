# bombus-v2

Bee hive (meliponário / colmeia) management backend. Kotlin + Spring Boot 3.4, Java 21, Maven, PostgreSQL + Flyway. Users talk to it through a **WhatsApp bot** (Twilio webhook → OpenAI tool-calling agent → TwiML reply, pt-BR) and a small REST API (`GET /v1/meliponarios/{id}` map snapshot) consumed by a separate frontend.

## Commands

```bash
mvn -q compile                         # compile
mvn test                               # all tests (integration tests need Docker for Testcontainers)
mvn test -Dtest=CountColmeiasServiceTest   # one class
docker compose -f docker/docker-compose.yml up -d   # local Postgres
mvn spring-boot:run -Dspring-boot.run.profiles=dev  # run (needs .env, see .env.example)
```

End-to-end verification of HTTP behavior uses the `verify-bombus` skill (launches a disposable instance on `127.0.0.1:18080`, signs Twilio webhooks, captures evidence).

## Layout

Feature-first hexagonal: each bounded context is `com.bombus.<context>/{domain,application,adapter}`.

- `colmeia/` — hives, status history, location, codes, counts, meliponário map + map controller and its exception advice (`adapter/inbound/web`).
- `chatbot/` — WhatsApp conversation: customer resolution, chat session (`sessao_chat`), OpenAI agent + tools (`ChatToolExecutor`, `ChatToolNames`) + Twilio webhook controller, signature validator, its exception advice (`adapter/inbound/web`).
- `shared/` — ownerless cross-cutting adapters only (health, `shared/adapter/inbound/web`); no domain logic, no context types.
- `config/` — composition root: all Spring wiring and `@ConfigurationProperties`.
- Boundaries enforced by `src/test/kotlin/com/bombus/architecture/ArchitectureTest.kt`.
- `src/main/resources/db/migration/` — Flyway `V<n>__<name>.sql`; never edit an applied migration, add a new one.
- `docs/planning/` — Refine plans (`.txt`). `docs/open-issues.md` — kept review findings / deferred work.

## Rules (always apply)

The canonical rule files are shared with Cursor and live in `.cursor/rules/`; edit them there.

@.cursor/rules/hexagonal-arch.mdc
@.cursor/rules/kotlin-springboot.mdc
@.cursor/rules/api.mdc
@.cursor/rules/tests.mdc

## Project conventions

- Domain language is Portuguese (`colmeia`, `meliponario`, `localizacao`, status names like `perdida`, `vendida`); code structure and comments are English. Bot replies are pt-BR, plain text (no Markdown bold, no "posso ajudar em algo mais?" closers).
- Use cases get an injected `Clock`; never call `now()` in the core.
- Tests: JUnit 5 + kotlin-test, unit tests fake outbound ports; persistence adapters use `*IntegrationTest` with Testcontainers Postgres (no H2).
- Commits: Conventional Commits with a context scope, e.g. `feat(colmeia): …`, `fix(chatbot): …`, `feat(api): …`, `fix(verify-bombus): …`.
- Never commit `.env`, `.env.verify`, or real Twilio/OpenAI secrets.
- When a chatbot tool is added/renamed, keep `.cursor/skills/verify-bombus/scripts/openai-stub.py` and its feature map in sync.

## Workflow

Feature work runs through `/lead`, which drives the phases with dedicated agents:

| Phase | Skill | Agent |
|---|---|---|
| Refine one-liner → plan in `docs/planning/` | `refine` | `refiner` |
| Plan + build one deliverable | `implement` | `implementer` |
| Review branch vs plan | `review` | `reviewer` |
| Prove HTTP behavior end-to-end | `verify-bombus` | `verifier` |

Each skill can also be invoked on its own (`/refine`, `/implement`, `/review`, `/verify-bombus`).
