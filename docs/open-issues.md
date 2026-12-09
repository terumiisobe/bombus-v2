# Open Issues

## epic-5 — ConversationAiPort + OpenAI adapter (review 2026-07-03)

- [x] ~~🟡 `CountVocabulary`/`SpeciesTerm`/`StatusTerm` are structurally identical to colmeia's `ColmeiaVocabulary`/`SpeciesRef`/`StatusRef` — documented as deliberate bounded-context decoupling (D6 maps between them); confirm this exact-mirror duplication is the intended tradeoff (`src/main/kotlin/com/bombus/chatbot/domain/CountVocabulary.kt`).~~ Resolved (package-layout restructure): the mirror types are gone; chatbot now uses colmeia's `ColmeiaVocabulary`/`SpeciesRef`/`StatusRef` directly through the colmeia domain (`ChatVocabularyResolver`).
- [ ] 🟢 `catch (_: Exception)` in `parseIntent`/`phraseReply` is broad (swallows programming errors too); consider narrowing to `RestClientException`/IO/JSON (`src/main/kotlin/com/bombus/chatbot/adapter/outbound/external/OpenAiConversationAdapter.kt`).
- [ ] 🟢 The `openAiRestClient` bean's bearer-auth + timeout wiring is not exercised by any test (adapter test builds a bare `RestClient`) (`src/main/kotlin/com/bombus/config/OpenAiConfig.kt`).

## epic-4 — Colmeia Count (review 2026-07-03)

- [ ] 🟢 `StatusColmeiaLookupAdapter.findIdByName` has no direct integration test — only exercised indirectly via `perdidaId` in `ColmeiaCountAdapterIntegrationTest`; the unknown-name → `null` path is only faked in the unit test (`src/main/kotlin/com/bombus/colmeia/adapter/outbound/persistence/StatusColmeiaLookupAdapter.kt`).
- [ ] 🟢 No test for a breakdown query that also carries an explicit `statusId` (the `includeStatusId` branch in `CountColmeiasService.breakdown`) (`src/main/kotlin/com/bombus/colmeia/application/CountColmeiasService.kt`).

## epic-6 — Chat session decisions (implemented in D6)

Decisions pinned down for the `sessao_chat` persistence (`ChatSessionPort` + `SessaoChatAdapter`) and the `HandleIncomingWhatsAppMessage` orchestration. All implemented:

- [x] **Session TTL: 15 minutes, sliding.** On each turn `expires_at = last_message_at + ttl` (refreshed every message). On read, a row with `expires_at <= now()` is treated as a fresh conversation (empty context) — expiry policy lives in `HandleIncomingWhatsAppMessageService` with an injected `Clock`.
- [x] **Context window: last 5 messages, bounded.** A "turn" is one `{role, text}` message; `conversation_context` is trimmed to the most recent `maxContextMessages` before persisting.
- [x] **Both values configurable** via `ChatSessionProperties` (`@ConfigurationProperties(prefix = "chatbot.session")`): `chatbot.session.ttl` (a `Duration`, default 15m) and `chatbot.session.max-context-messages` (default 5).

Deferred (out of scope for D6, tracked for later):

- [ ] 🟡 **Async Twilio REST reply escape hatch (D-3).** The reply is currently returned synchronously as TwiML in the webhook response (`TwilioWhatsAppWebhookController`), which is fine while a turn (2 DB queries + 1-2 LLM calls, ~1-3s) fits inside Twilio's ~10-15s webhook timeout. If real-world LLM latency starts exceeding that budget, switch to: immediately `200` the webhook, compute, then send the message via a second outbound Twilio REST call. Would introduce a `WhatsAppSenderPort` (defined-but-unimplemented for now per the plan) + a Twilio REST adapter and Account SID/API credentials — no chatbot core changes. Only worth doing if timeouts are observed in practice.

## verify/CI hardening review (2026-12-02)

- [ ] 🟡 Missing or invalid `X-User-Id` on `GET /v1/meliponarios/{id}` yields 403 instead of the intended 401: `ResponseStatusException(UNAUTHORIZED)` triggers an error dispatch to `/error`, which `SecurityConfig` denies (`denyAll`), so the default 403 wins. `MeliponarioMapControllerTest` (MockMvc) does not do error dispatches so it cannot see this. Fix by permitting `/error` or writing the 401 directly; add an integration test with a real error dispatch (`src/main/kotlin/com/bombus/config/SecurityConfig.kt`, `MeliponarioMapController.kt`).

## package-layout restructure — deferred (2026-12-05)

- [ ] 🟡 (F-a) Reword `hexagonal-arch.mdc` rule #3 and the first PR-checklist item to allow Spring stereotypes, `@Transactional` and `@ConfigurationProperties` in `application/`. Today they contradict `kotlin-springboot.mdc` (`.cursor/rules/hexagonal-arch.mdc`).
- [ ] 🟡 (F-b) Decide where the `@ConfigurationProperties` classes in `application/` belong: `ColmeiaCountProperties` (including its disposition logic `releasesCode`/`isDispositionStatus`, used by colmeia services and `MeliponarioMapAdapter`), `ChatSessionProperties`, `ChatbotAgentProperties`. Options: move to `config/`, or a domain policy type built in `config/`.
- [ ] 🟢 (F-c) Decide whether adapters may depend on config properties (`TwilioWhatsAppWebhookController` -> `TwilioProperties`, `OpenAiConversationAdapter` -> `OpenAiProperties`), or make it an ArchitectureTest rule.
- [ ] 🟢 `CountColmeiasServiceTest` has no SPECIES-only breakdown test with a `speciesId` filter (`src/test/kotlin/com/bombus/colmeia/application/CountColmeiasServiceTest.kt`).
- [ ] 🟢 The `count_colmeias` tool description (`COUNT_COLMEIAS_DEF` in `ChatToolExecutor`) could say that SPECIES-only breakdowns exclude perdida/vendida (`src/main/kotlin/com/bombus/chatbot/application/ChatToolExecutor.kt`).
- [ ] 🟢 `openai-stub.py` only issues `groupBy: []`, so verify-bombus cannot prove the S2b breakdown rule end-to-end; it is covered by `CountColmeiasServiceTest` and `ColmeiaCountAdapterIntegrationTest` (`.cursor/skills/verify-bombus/scripts/openai-stub.py`).

## whatsapp-onboarding PR-A — deferred (2026-12-09)

- [ ] 🟢 Hive `lat`/`lng` in `MeliponarioMapResponse` use `@Schema(nullable = true)`, which springdoc ignores in OpenAPI 3.1, so `/v1/api-docs` shows them as non-null numbers. Switch to `types = ["number", "null"]` (check that `format: double` survives) and extend `OpenApiDocsIntegrationTest` (`src/main/kotlin/com/bombus/colmeia/adapter/inbound/web/MeliponarioMapDtos.kt`).
- [x] 🟢 `WhatsAppUserLookupPort.findActiveByPhone` keeps its name although V10 dropped `usuario_whatsapp.active` (a row now means linked). Rename to `findByPhone` when PR-B touches the lookup (port, adapter, `ResolveCustomerService`, two tests).
- [ ] 🟢 verify-bombus seed values are email-shaped strings now stored in `usuario.nome` (e.g. `verify-map-member@example.com`); cosmetic, rename when the recipes are next touched.
- [ ] 🔴 **Blocks deploying PR-B (onboarding).** The deployed map frontend rejects `"address": null` from `GET /v1/meliponarios/{id}`: its response validator throws "address must be a string" and the map shows "unavailable". Found in the PR-A pre-deploy check on a restored prod copy. No production yard has a NULL address today, but PR-B registration creates yards without one. Fix the frontend (separate repository) to accept `address: string | null` before deploying PR-B.
