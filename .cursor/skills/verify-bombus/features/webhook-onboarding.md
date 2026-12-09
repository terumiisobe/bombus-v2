# Webhook onboarding

A correctly signed WhatsApp message from a phone with no `usuario_whatsapp` row is answered by the onboarding agent (grounded in the Bombus knowledge document) instead of the linked-customer agent. The prospect can register an account by giving a name and a meliponário name and confirming them in a later message. Registration creates the `usuario`, the `usuario_whatsapp` link, a meliponário (no address, owned by the user) and the membership in one step. Unregistered numbers are capped at 30 messages per day (calendar day in `America/Sao_Paulo`).

## Sub-features

- `onboarding-greeting` answers a first message from an unknown phone with the onboarding agent, creates a `sessao_onboarding` row and no account.
- `onboarding-no-hive-tools` keeps a prospect from reaching hive tools: asking about hives still gets the onboarding agent whose only tool is `register_account`.
- `onboarding-register` proposes the values (needs_confirmation, draft stored, no account), then a confirmed message creates the account, the welcome reply and the rows.
- `onboarding-then-normal` after registration the same phone is a linked customer (tool-calling agent) and the new yard shows `"address":null` on the map API.
- `onboarding-same-turn-confirm-rejected` a first message that already says "confirmo" does not register: confirmation needs a stored draft from an earlier turn.
- `onboarding-cap` the 31st message of the day from one unregistered phone gets the fixed cap reply and never reaches the model.
- `onboarding-logs-masked` the app log never contains a full prospect phone number.

## How to get to it (user POV)

- Anyone whose number is not linked sends any WhatsApp text to the Bombus number (no prior setup).
- Locally: `post-webhook.sh` from a fresh `+1555001xxxx` phone; no seeding.

## Driving it with curl

Preconditions:

- Doctor PASS; app has booted once (Flyway tables incl. `sessao_onboarding`). Env from `runs/<RUN_ID>/meta.env` exported (`BASE_URL`, `TWILIO_AUTH_TOKEN`, `TWILIO_PUBLIC_BASE_URL`, `RUN_DIR` log at `runs/<RUN_ID>/app.log`).
- App launched with `OPENAI_BASE_URL` pointing at `scripts/openai-stub.py` (e.g. `python3 .cursor/skills/verify-bombus/scripts/openai-stub.py 18099 > .cursor/skills/verify-bombus/runs/<RUN_ID>/stub.log 2>&1 &`, then `OPENAI_BASE_URL=http://127.0.0.1:18099/v1`). Without the stub the prospect gets `Desculpe, não consegui processar sua mensagem agora. Tente de novo em instantes.` and nothing below is proven.
- Fresh phones only (rows persist between runs): `+15550010001` (main flow, sub-features 1 to 4), `+15550010002` (same-turn confirm), `+15550010003` (cap). To rerun, delete the onboarding rows (`$PSQL -c "DELETE FROM sessao_onboarding WHERE phone_number IN ('+15550010001','+15550010002','+15550010003')"`) and, for `+15550010001` after registration, use a different phone instead: the created `usuario` rows are not removed by the recipe.
- `PSQL="docker exec -i bombus-postgres psql -U bombus_usr -d bombus -v ON_ERROR_STOP=1"`.

- **`onboarding-greeting`.** `.cursor/skills/verify-bombus/scripts/post-webhook.sh --from '+15550010001' --body 'oi' --out .cursor/skills/verify-bombus/artifacts/webhook-onboarding/greeting.xml --headers .cursor/skills/verify-bombus/artifacts/webhook-onboarding/greeting.headers.txt`. Observable: `HTTP 200`; TwiML `<Message>` is exactly `Stub onboarding. base=sim ferramentas=register_account` (`base=sim` proves the knowledge document reached the system prompt). SQL: `$PSQL -c "SELECT phone_number, message_count, jsonb_array_length(conversation_context) AS turns, draft_nome FROM sessao_onboarding WHERE phone_number='+15550010001'"` shows `message_count` 1, `turns` 2, `draft_nome` empty; `$PSQL -c "SELECT count(*) FROM usuario_whatsapp WHERE phone_number='+15550010001'"` shows 0.
- **`onboarding-no-hive-tools`.** Same phone: `post-webhook.sh --from '+15550010001' --body 'quantas colmeias eu tenho' --out .../webhook-onboarding/no-hive-tools.xml`. Observable: `HTTP 200`; TwiML is again `Stub onboarding. base=sim ferramentas=register_account` (not a `count_colmeias` echo). `message_count` is now 2.
- **`onboarding-register` (propose).** Same phone: `post-webhook.sh --from '+15550010001' --body 'nome Ana Teste meliponario Flor do Campo' --out .../webhook-onboarding/propose.xml`. Observable: `HTTP 200`; TwiML contains `Ok. Resultado da ferramenta:` and `needs_confirmation` with the two values (the stub lowercases the user text, so the values are `ana teste` / `flor do campo`; quotes in the JSON may be XML-escaped). SQL: `$PSQL -c "SELECT draft_nome, draft_meliponario_nome, draft_proposed_at FROM sessao_onboarding WHERE phone_number='+15550010001'"` shows `ana teste | flor do campo | <timestamp>`; `usuario_whatsapp` for the phone still 0 rows.
- **`onboarding-register` (confirm).** Same phone: `post-webhook.sh --from '+15550010001' --body 'confirmo nome Ana Teste meliponario Flor do Campo' --out .../webhook-onboarding/confirm.xml`. Observable: `HTTP 200`; TwiML contains `Pronto, ana teste! Sua conta e o meliponário flor do campo foram criados.` and `Sugestão de ordem`, and does not contain `localiza`. SQL checks:

```bash
$PSQL <<'SQL'
SELECT u.id, u.nome, uw.phone_number FROM usuario u JOIN usuario_whatsapp uw ON uw.usuario_id = u.id WHERE uw.phone_number = '+15550010001';
SELECT m.id, m.name, m.address, m.owner_id FROM meliponario m JOIN usuario_whatsapp uw ON uw.usuario_id = m.owner_id WHERE uw.phone_number = '+15550010001';
SELECT mm.usuario_id, mm.meliponario_id FROM meliponario_membro mm JOIN usuario_whatsapp uw ON uw.usuario_id = mm.usuario_id WHERE uw.phone_number = '+15550010001';
SELECT count(*) AS onboarding_rows FROM sessao_onboarding WHERE phone_number = '+15550010001';
SELECT jsonb_array_length(sc.conversation_context) AS turns FROM sessao_chat sc JOIN usuario_whatsapp uw ON uw.id = sc.usuario_whatsapp_id WHERE uw.phone_number = '+15550010001';
SQL
```

  Expected: usuario `nome` `ana teste` with the phone linked; one meliponario `flor do campo` with `address` NULL and `owner_id` = that usuario; one `meliponario_membro` row for that pair; `onboarding_rows` 0; `sessao_chat` `turns` 2 (the registering message and the welcome). App log: `grep 'onboarding_registered' runs/<RUN_ID>/app.log` has one line `onboarding_registered phone=***0001 userId=<n> meliponarioId=<n>`.
- **`onboarding-then-normal`.** Same phone, now linked: `post-webhook.sh --from '+15550010001' --body 'quantas colmeias eu tenho' --out .../webhook-onboarding/normal.xml`. Observable: `HTTP 200`; TwiML contains `Ok. Resultado da ferramenta:` with `"total":0` (the `count_colmeias` echo, so the customer agent answered). Then `curl -sS -i -H 'X-User-Id: <usuario.id from the SQL above>' "$BASE_URL/v1/meliponarios/<meliponario.id>"`: `200` and body contains `"farmName":"flor do campo"` and `"address":null`.
- **`onboarding-same-turn-confirm-rejected`.** Fresh phone: `post-webhook.sh --from '+15550010002' --body 'confirmo nome Ana Teste meliponario Flor do Campo' --out .../webhook-onboarding/same-turn.xml`. Observable: `HTTP 200`; TwiML contains `needs_confirmation` (not `Pronto,`). SQL: `usuario_whatsapp` for `+15550010002` 0 rows; `sessao_onboarding` has the draft columns set.
- **`onboarding-cap`.** Fresh phone `+15550010003`:

```bash
for i in $(seq 1 30); do .cursor/skills/verify-bombus/scripts/post-webhook.sh --from '+15550010003' --body 'oi' >/dev/null 2>&1; done
.cursor/skills/verify-bombus/scripts/post-webhook.sh --from '+15550010003' --body 'oi cap-31' --out .cursor/skills/verify-bombus/artifacts/webhook-onboarding/cap.xml --headers .cursor/skills/verify-bombus/artifacts/webhook-onboarding/cap.headers.txt
```

  Observable: the 30 replies are `Stub onboarding. base=sim ferramentas=register_account`; the 31st is `HTTP 200` with exactly `Você chegou ao limite de mensagens de hoje para números sem conta. Tente de novo amanhã.`. `message_count` in `sessao_onboarding` is 31. `grep -c "oi cap-31" runs/<RUN_ID>/stub.log` is 0 (the model was never called); `grep onboarding_cap_hit runs/<RUN_ID>/app.log` shows `phone=***0003 count=31 cap=30`.
- **`onboarding-logs-masked`.** `grep -cE '5550010001|5550010002|5550010003' .cursor/skills/verify-bombus/runs/<RUN_ID>/app.log` is 0 (also check with `+1555001`). Lines such as `onboarding_turn phone=***0001 count=1/30 outcome=reply tools=` exist.
- **Proof.** Keep the XML and header files, SQL outputs, and the log excerpts (`onboarding_turn`, `onboarding_registered`, `onboarding_cap_hit`) under `artifacts/webhook-onboarding/`. Record that OpenAI was stubbed.

## Gotchas

- The stub cannot judge grounding (the base_de_conhecimento answers, basic-plan-only, contact e-mail): `base=sim` only proves the document was in the prompt. Real-model behavior needs a manual run.
- The stub lowercases the user text, so registered values are lowercase (`ana teste`, `flor do campo`), unlike the plan's `Ana Teste`.
- The stub's regex `nome (.+?) meliponario (.+)` takes everything to the end of the message as the meliponário name, so the confirmation must put `confirmo` first (`confirmo nome ... meliponario ...`), not last; a trailing `confirmo` would change the values and fail the draft match.
- A confirmation only counts against a draft stored in an earlier turn with the same values (case-insensitive); a first message with `confirmo` is rejected by design.
- The cap day is the `America/Sao_Paulo` calendar day; rows persist across runs, so use fresh phones or delete the `sessao_onboarding` rows. A run crossing midnight in that zone resets the counter.
- Phones in the log are masked `***NNNN` (last four digits); never grep for a full number expecting a hit.
- After registration the number is a normal customer; the onboarding row is gone, so a repeat run on the same phone is no longer onboarding.
- The onboarding turn is a blocking OpenAI call outside any DB transaction; do not interpret a slow stub as a hang.
