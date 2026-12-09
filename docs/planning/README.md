# Planning index

Convention: new Refine plans go in `docs/planning/<kebab-slug>.txt`.

Only one plan is committed today: [whatsapp-colmeia-count-bot.txt](whatsapp-colmeia-count-bot.txt) (added in 0c27caa),
which covers Epics 1-6 (deliverables D1-D6). All other plans, epics, and deliverables referenced below were not
committed as plan documents; the only evidence of them is git history (commit messages, merge commits, branch names)
and `docs/open-issues.md`. One extra plan, `chat-issue-fixes.txt`, was committed in dd05181 and deleted in 0aa5ea2
(still readable with `git show dd05181:docs/planning/chat-issue-fixes.txt`).

Index built from `git log` on `main`. "PR" numbers come from `(#n)` in subjects or merge commits.

## whatsapp-colmeia-count-bot.txt (plan exists)

| Epic / deliverable | What shipped | Commits | PR |
|---|---|---|---|
| Epic 1 / D1 Foundations | Flyway baseline (V1), Postgres boot | 32ef7d2 | #1 |
| Epic 2 / D2 Inbound channel | Twilio webhook, signature validation, hardening | 72d54aa, 241b260 | #2 |
| Epic 3 / E3-D1..D3 Customer identity | Customer resolution core, `usuario_whatsapp` lookup, webhook wiring, manual-test docs | 0c5b145, 0c538df, 0cff3cf, 3429415 | #3 |
| Epic 4 / D4 Counting | Seed statuses in V2, count core (D4.2), breakdowns, vocabulary listing (D4.4) | c53b4b1, 37a56d7, 3477d25, 6a1f4ce | none (direct to main) |
| Epic 5 / D5 AI port + OpenAI adapter | `ConversationAiPort`, OpenAI adapter, `OPENAI_API_KEY` docs | bd9c699, d7fcd5a | #4 |
| Epic 6 / D6 Orchestration | `HandleIncomingWhatsAppMessage` with `sessao_chat` | 6900509 | #5 |

## package-layout-restructure.txt (implemented on branch claude/focused-fermat-fg8y3b)

Refactor to feature-first contexts with layer-first insides: chatbot stops surfacing excluded disposition statuses,
species-only breakdowns exclude perdida/vendida (S2b),
Twilio web code into `chatbot`, health into `shared`, per-context exception advices, legacy
`com.bombus.{adapter,application,domain}` scaffolding removed, ArchUnit guard, verify gate, `hexagonal-arch.mdc`
rewritten. One PR, steps S1-S10 (plus S2b) and verify gate G1.

| Step | What | Commits | PR |
|---|---|---|---|
| S1-S10, S2b (+G1) | see plan section 6 | see branch claude/focused-fermat-fg8y3b | [#40](https://github.com/terumiisobe/bombus-v2/pull/40) |

## whatsapp-onboarding.txt (plan exists, not implemented)

Two PRs. PR-A: phone-only accounts (V10 drops `usuario.email`/`password_hash` and `usuario_whatsapp.active`, adds
`nome`; `meliponario.address` nullable; map API returns `address: null`). PR-B: onboarding for unregistered WhatsApp
numbers (grounded Q&A from a pt-BR knowledge doc, confirmed self-registration in one short transaction, no transaction
during LLM calls, daily message cap, masked INFO logs, `sessao_onboarding` in V11).

| PR | Steps | What | Commits | PR |
|---|---|---|---|---|
| PR-A | S1-S3 (+GA) | V10, seeds/docs, map `address: null` | TBD | TBD |
| PR-B | S4-S16 (+G1) | onboarding; see plan section 6 | TBD | TBD |

## Later work (no plan document committed)

Ids below come from commit subjects; names of the originating plans are TBD (not in the repo).

| Id | What shipped | Commits | PR |
|---|---|---|---|
| V3 `desconhecido` | Status `desconhecido` added (V3), local Postgres aligned to 17; canvas of the new schema (4388bac) | c416df8, 4388bac | none (direct to main) |
| Render cold start | `/health` endpoint, lazy-friendly defaults, leaner image (dockerfile added in 8352a4a) | 1528873, 8352a4a | none (direct to main) |
| Agent loop | Replaced intent gate with bounded OpenAI tool-calling loop | 4998eb5 | #6 |
| verify-bombus skill | Local end-to-end verification skill; later syncs with tools | cc2ad4f, ea03763, 52f44fe | #7, #24 (merge), #31 (merge) |
| Manager CRUD tools | `list/create/update/delete` bot tools | cc55b8d | #8 |
| Count accuracy / vocabulary | Reject unknown ids; resolve species/status by name | 86db3ed, 4f8ff75 | #9, #10 |
| Tone | Natural dialogue tone, first-turn capability intro | c0d50a7 | #11 |
| vendida | Status `vendida` (V5), dual exclude, `desenvolvendo` restored | c981115 | #12 |
| Multi-owner meliponário | `meliponario_membro` (V6) and membership-scoped access | b80370f, f9565ba, 8d9edab, f0bde76, dcf7ed9 | #13 (merge) |
| Field visits D1-D5 | D1 enrich history (V7), D2 record status as visit, D3 visit framing in chat, D4 soft disposition policy, D5 history by code | 7dff05a, c79d721, 22a2c65, d4b47f0, e702324 | #14, #15, #16, #17, #18 |
| Chat issue fixes | Edit by id, stop treating "listar" as count; confirm null-code create; delete inactive like others; scientific name and history format; prompt hardening | dd05181, 432eb42, 1ad33db, 63b9a57, 8e42a86 | #19 (merge), #20 (merge), #21, #22 (merge) |
| `sample_colmeias` | Bounded "quais" sample tool | 86c3e7f | #23 (merge) |
| Hive GPS | WhatsApp location pins, `record_colmeia_location`, V8 drops `accuracy_meters`; UX fixes | 882fd4c, de97fed | #25, #26 |
| Reply style | No Markdown bold in create/detail; no helpful closers | 6018f61, e23fdb2 | #27, #28 |
| Map API | `GET /v1/meliponarios/{id}`, address field, CORS for local Vite and hosted frontend | d727df8, 0343ac1, 6eada88, fe9d389 | #29, #30, #32, #33 |
| Lost/sold D1 | Hold code for pinned disposed hives (V9 clear events) | 43f382c | #34 (merge) |
| Map: omit removed disposed | Disposed hives without live pin omitted from map | c20bdbe | #35 |
| Visit-2 | `release_colmeia_code` for disposed pins | f4783b5 | #36 |

Other review findings are tracked in [../open-issues.md](../open-issues.md), keyed by epic (epic-4, epic-5, epic-6).

Unmerged branches seen locally/remotely (`claude/hopeful-mendel-olp6vf`, `claude/verify-ci-hardening`) are not indexed.
