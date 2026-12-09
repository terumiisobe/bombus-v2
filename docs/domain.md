# Domain glossary and rules

Domain language is Portuguese; English glosses in parentheses. Everything here is derived from the Flyway migrations
(`src/main/resources/db/migration/`), `com.bombus.colmeia`, `com.bombus.chatbot`, and the tests. See
[data-model.md](data-model.md) for columns and constraints.

## Entities

| Term | Table | Meaning |
|---|---|---|
| usuario (user) | `usuario` | A person, identified by a linked WhatsApp phone (phone-only account, no email or password); optional `nome` (since V10). Owns/joins meliponários. No code creates users; rows are seeded by hand (see README). |
| usuario_whatsapp | `usuario_whatsapp` | A WhatsApp phone number (E.164 with `+`) linked to a `usuario`. A row means linked; unlinking/blocking = deleting the row (V10 dropped `active`). |
| meliponario (meliponary, bee yard) | `meliponario` | A named site with an optional free-text address (nullable since V10) that holds colmeias. `owner_id` = primary/creator user, not used for access. The map API returns `address: null` for yards without one. |
| meliponario_membro (membership) | `meliponario_membro` | (usuario, meliponario) row = that user may see and change that yard and its hives. |
| colmeia (hive) | `colmeia` | One hive: optional integer `code`, `species_id`, `meliponario_id`, optional `start_date`. Has no status column. |
| status da colmeia | `status_colmeia` | Status vocabulary (see below). |
| histórico de status / visita (visit) | `colmeia_status_historico` | Append-only status log per hive. Latest row = current status. Each row is also a "field visit": `recorded_at`, optional `recorded_by_user_id`, optional `note` (max 280 chars in the use case, VARCHAR(280) in DB). |
| localizacao (location) | `localizacao` | Append-only GPS rows per hive. Latest row = current. Both coordinates null = "clear event". |
| especie (species) | `especie` | Species vocabulary seeded in V2 (abbreviation, common name, scientific name; 10 rows, e.g. `JT` Jataí). |
| sessao_chat (chat session) | `sessao_chat` | One row per WhatsApp user holding the recent conversation turns (JSONB) and an expiry. |

## Status vocabulary and lifecycle

Names in `status_colmeia` after all migrations (V2–V5):

| id | name | Notes |
|---|---|---|
| 1 | `desenvolvendo` | Default status on create (`CreateColmeiaService.DEFAULT_CREATE_STATUS`). V4 renamed it to `em_desenvolvimento`; V5 renamed it back, so `desenvolvendo` is canonical. |
| 2 | `recuperando` | |
| 3 | `estavel` | |
| 4 | `perdida` (lost) | Soft exit. |
| 5 | `desconhecido` | Added in V3. Counts as active (not a soft exit). |
| 6 | `vendida` (sold) | Added in V5. Soft exit. |

- The map API exposes them as English strings: `developing`, `recovering`, `stable`, `lost`, `unknown`, `sold`
  (`MeliponarioMapStatusMapper`).
- There is no enforced state machine: any status can be appended after any other (`RecordColmeiaStatusService` only
  checks the status exists). Appending the same status again is allowed and still records a visit.
- Current status = latest `colmeia_status_historico` row by `recorded_at DESC, id DESC`. A hive with no history row
  reads as "sem status" (create always inserts one).

### Soft exits vs hard delete

- Soft exit (saída soft) = the hive left the plantel but the record stays: set status `perdida` or `vendida` via
  `update_colmeia` (a recorded visit). The list lives in `colmeia.default-excluded-statuses` (`application.yml`,
  `ColmeiaCountProperties`); it is also called "disposition" statuses in code.
- Soft exits are excluded from a plain/species count and the default list. A count that names a status explicitly
  (including `vendida`/`perdida`) counts only that status.
- Grouped counts: a breakdown that includes STATUS applies no default exclusion (perdida/vendida show as their own
  rows); a SPECIES-only breakdown with no named status applies the same exclusion as a plain count, so per-species
  rows and the total count only actual hives; a named status always replaces the exclusion.
- Hard delete (`delete_colmeia`) permanently removes the hive; history and locations go with it
  (`ON DELETE CASCADE`). The bot is instructed to use it only when the user clearly says excluir / apagar / deletar / remover cadastro
  (system prompt in `OpenAiConversationAdapter`, `DELETE_COLMEIA_DEF`) and after one confirmation, never to mark perdida/vendida. On the first delete
  confirmation in a conversation it mentions perdida/vendida as an alternative once. Deleting an already
  perdida/vendida hive uses the same flow.
- Product rule (D-0): counting colmeias (all) returns only actual bee hives; perdida/vendida are retrieved only when
  searched by that specific status. This is a colmeia rule; the bot does not surface which statuses were left out.

## Colmeia code rules

- `code` is a nullable INT with no DB unique constraint. Uniqueness is enforced in the application
  (`ColmeiaCodeAvailability`, `OwnedColmeiaAdapter.isCodeTaken`) and scoped to one meliponário.
- Codes below 1 are rejected as `CodeTaken`. `null` is allowed (hive "sem código"); the bot asks for confirmation
  before creating without a code.
- "Soft uniqueness": a hive in `perdida`/`vendida` does not block its code, unless it still has a live pin
  (latest `localizacao` row has coordinates). Active hives (any other status, or no status) always block.
- Code stays on the row after a soft exit; it is not cleared.
- Update/delete by code resolve to the active hive when one exists; if the only match is a perdida/vendida hive it
  resolves to that one; several inactive matches without an active one raise `AmbiguousDisposition`; several active
  raise `AmbiguousCode` (`ResolveColmeiaIdService`).
- `ColmeiaActiveCodeResolver` is currently unused (only its own test references it) and its rule (ignore perdida/vendida
  rows) differs from the live `ResolveColmeiaIdService`; the live behavior is the one described above.
- Release: `release_colmeia_code` (`ReleaseColmeiaCodeService`) appends a clear event for a perdida/vendida hive that
  still has a live pin, freeing the code. Errors: `NotDispositionStatus` for active hives, `NoLivePinToClear` when
  there is no live pin (the tool then reports `already_free`). It is never done automatically by `update_colmeia`.
  Commits call this "visit 2" (f4783b5); the pin hold is "D1" (43f382c).

## Location pins

- `localizacao` is append-only; current = latest by `recorded_at, id`.
- Live pin = both latitude and longitude set; clear event = both NULL (DB check `localizacao_coords_both_or_neither`,
  V9). Presence in code: `LivePin`, `Cleared`, `NeverPinned` (`HiveLocationPresence`).
- Coordinates are validated in the use case: latitude -90..90, longitude -180..180.
- Source is the WhatsApp location pin: the webhook forwards Twilio `Latitude`/`Longitude`/`Address`/`Label`, which
  `IncomingMessage.textForAgent()` turns into a `[localização WhatsApp] latitude=… longitude=…` line for the agent.
  Accuracy is not stored (dropped in V8).
- Map visibility: active hives always appear (null lat/lng if never pinned); disposed hives appear only while they have
  a live pin (`includeOnMeliponarioMap`).

## Membership and access

- Access to a meliponário and its colmeias is solely a row in `meliponario_membro` (V6; backfilled from
  `meliponario.owner_id`). `owner_id` is not used for access.
- `MeliponarioAccessSql` defines two shared SQL fragments, `ACCESSIBLE_COLMEIA` (by `c.meliponario_id`) and
  `ACCESSIBLE_MELIPONARIO` (by `m.id`), an `EXISTS` on `meliponario_membro` for `:userId`. Owned-colmeia list/find/
  delete, count, location, history, and map queries use them. The exception is `isCodeTaken` (`CODE_TAKEN_SQL` in
  `OwnedColmeiaAdapter`), which is scoped by `meliponario_id` only.
- New hives are created in the user's first accessible meliponário (lowest id). A user with none gets `NoMeliponario`.
  No code in the repo creates meliponários or memberships; TBD how they are provisioned beyond manual SQL/the V6 backfill.
- Map API: non-members and unknown yards both get 404.

## WhatsApp bot

Flow per message (`HandleIncomingWhatsAppMessageService`): resolve phone to user (unknown number: fixed "not linked"
reply) → load session → bounded OpenAI tool-calling loop (max 3 rounds, `chatbot.agent.max-tool-rounds`) → save session
→ reply. On blank/failed/over-limit completions it sends `ChatbotAgentProperties.fallbackReply`. Session: sliding TTL
15 min, last 5 messages (`chatbot.session.*`); an expired session reads as a fresh conversation. Tools never receive
numeric ids from the model; species/status are resolved by name.

| Tool (`ChatToolNames`) | What it does |
|---|---|
| `count_colmeias` | Totals of the user's hives, optional species/status filter and SPECIES/STATUS breakdown. |
| `sample_colmeias` | Bounded sample (default 20, max 50) of hives matching a filter, for "quais". |
| `list_vocabulary` | Valid species and status names. |
| `detail_colmeia` | One hive by code: species (with scientific name), status, last visit. |
| `list_colmeia_history` | Last N visits for a hive by code (default 10, max 50), older first. |
| `create_colmeia` | Register a hive (species required, code asked for, default status `desenvolvendo`, start date defaults to now). |
| `update_colmeia` | Record a visit/status (including soft exit perdida/vendida), optional note; confirms once if the hive is already inactive. |
| `delete_colmeia` | Hard delete after explicit confirmation. |
| `record_colmeia_location` | Attach a WhatsApp location pin to a hive (registry update, not a visit). |
| `release_colmeia_code` | Clear the pin of a perdida/vendida hive to free its code, after one confirmation. |

Reply style (system prompt in `OpenAiConversationAdapter`, tool descriptions in `ChatToolExecutor`; see commits
e23fdb2, 6018f61, de97fed, c0d50a7):

- pt-BR, short, factual; no generic "estou aqui para ajudar" tone.
- Plain text only: no Markdown (no `**bold**`, italics, lists, code blocks).
- No helpful closers ("se precisar de mais alguma coisa…", "é só avisar", "estou por aqui").
- First interaction in a fresh session with a greeting/help request: one or two sentences listing capabilities.
- Location: never ask the user to type coordinates, never echo lat/long/address; reply with the hive code and a check mark.
- History lines: older first, date only; hive create/detail include the scientific name; a hive with a null code is described as "sem código" and a code is never invented.
- Numbers come only from tool results.
