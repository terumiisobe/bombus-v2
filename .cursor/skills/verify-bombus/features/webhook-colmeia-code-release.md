# Webhook colmeia code release

When a hive is marked `perdida` or `vendida` while it still has a live GPS pin, it keeps holding its code, so a new hive cannot reuse that number. The user frees the code explicitly ("código 21 liberado"), which clears the pin. A disposed hive that never had a pin (or whose pin was already cleared) does not hold its code.

## Sub-features

- `hold-pinned-disposed` blocks creating a hive with a code held by a pinned `perdida`/`vendida` hive (`CodeTaken`).
- `free-never-pinned` lets a code of a never-pinned disposed hive be reused immediately.
- `release-confirm` asks for confirmation first (`confirmation_required`), changing nothing.
- `release-confirmed` clears the pin on `confirmed=true` and replies `released`; the code can then be reused.
- `already-free` answers `already_free` when the disposed hive has no live pin.
- `not-disposition` refuses active hives (`not_disposition`).
- `map-omits-released` drops the released hive from the meliponário map snapshot.

## How to get to it (user POV)

- A linked customer tells the bot in WhatsApp that a code is liberado / to liberar o código of a hive already perdida or vendida, then confirms when asked.
- Locally via signed webhook posts with `post-webhook.sh` and the OpenAI stub.

## Driving it with curl

Preconditions:

- Doctor PASS; app has booted once; env exported from `meta.env`; app launched with `OPENAI_BASE_URL` pointing at `scripts/openai-stub.py` (see `webhook-location-pin`).
- Seed (`PSQL="docker exec -i bombus-postgres psql -U bombus_usr -d bombus -v ON_ERROR_STOP=1"`):

```bash
$PSQL <<'SQL'
INSERT INTO usuario (email, password_hash) VALUES ('verify-release@example.com', 'x') ON CONFLICT (email) DO NOTHING;
INSERT INTO usuario_whatsapp (usuario_id, phone_number, display_name, active)
SELECT id, '+15550003333', 'Verify Release', true FROM usuario WHERE email = 'verify-release@example.com'
ON CONFLICT (phone_number) DO UPDATE SET active = true;

DO $$
DECLARE
  me bigint := (SELECT id FROM usuario WHERE email = 'verify-release@example.com');
  yard bigint; hive bigint;
BEGIN
  INSERT INTO meliponario (name, address, owner_id) VALUES ('Verify Release Yard', 'Rua das Abelhas 3', me) RETURNING id INTO yard;
  INSERT INTO meliponario_membro (usuario_id, meliponario_id) VALUES (me, yard);

  -- 21: vendida WITH live pin -> holds its code
  INSERT INTO colmeia (code, species_id, meliponario_id, start_date) VALUES (21, 1, yard, now() - interval '60 days') RETURNING id INTO hive;
  INSERT INTO colmeia_status_historico (colmeia_id, status_id, recorded_at) VALUES (hive, (SELECT id FROM status_colmeia WHERE name = 'vendida'), now() - interval '2 days');
  INSERT INTO localizacao (colmeia_id, latitude, longitude, recorded_at) VALUES (hive, -23.55, -46.63, now() - interval '30 days');

  -- 22 and 24: perdida, never pinned -> code already free
  INSERT INTO colmeia (code, species_id, meliponario_id, start_date) VALUES (22, 1, yard, now() - interval '60 days') RETURNING id INTO hive;
  INSERT INTO colmeia_status_historico (colmeia_id, status_id, recorded_at) VALUES (hive, (SELECT id FROM status_colmeia WHERE name = 'perdida'), now() - interval '2 days');
  INSERT INTO colmeia (code, species_id, meliponario_id, start_date) VALUES (24, 1, yard, now() - interval '60 days') RETURNING id INTO hive;
  INSERT INTO colmeia_status_historico (colmeia_id, status_id, recorded_at) VALUES (hive, (SELECT id FROM status_colmeia WHERE name = 'perdida'), now() - interval '2 days');

  -- 23: active, with live pin
  INSERT INTO colmeia (code, species_id, meliponario_id, start_date) VALUES (23, 1, yard, now() - interval '60 days') RETURNING id INTO hive;
  INSERT INTO colmeia_status_historico (colmeia_id, status_id) VALUES (hive, (SELECT id FROM status_colmeia WHERE name = 'estavel'));
  INSERT INTO localizacao (colmeia_id, latitude, longitude) VALUES (hive, -23.56, -46.64);
END $$;
SQL
```

- Helpers: `SAY() { .cursor/skills/verify-bombus/scripts/post-webhook.sh --from '+15550003333' --body "$1"; }` and `LAST="SELECT c.code, l.latitude, l.longitude, l.recorded_at FROM localizacao l JOIN colmeia c ON c.id = l.colmeia_id WHERE c.code IN (21,23) ORDER BY l.id"`.

- **Pinned disposed hive holds the code.** `SAY 'criar codigo 21'`. Observable: `HTTP 200`; reply carries `"error":"CodeTaken"`; `SELECT count(*) FROM colmeia WHERE code = 21` still `1`.
- **Never-pinned disposed hive frees the code.** `SAY 'criar codigo 22'`. Observable: reply carries a created hive for code 22 (no `CodeTaken`); `SELECT count(*) FROM colmeia WHERE code = 22` is `2`.
- **Release asks first.** `SAY 'liberar código 21'`. Observable: reply carries `confirmation_required` mentioning `vendida`; `$PSQL -c "$LAST"` unchanged (one row for code 21 with coordinates).
- **Release confirmed.** `SAY 'confirmo liberar código 21'`. Observable: reply carries `"released":true`; `$PSQL -c "$LAST"` shows a new latest row for code 21 with `NULL` latitude and longitude (older pin row kept); `GET /v1/meliponarios/<yard>` as a member (see `meliponario-map`) no longer lists code `21`.
- **Code reusable after release.** `SAY 'criar codigo 21'`. Observable: created, no `CodeTaken`.
- **Already free.** `SAY 'confirmo liberar código 24'`. Observable: reply carries `already_free`; no new `localizacao` row for code 24.
- **Active hive refused.** `SAY 'confirmo liberar código 23'`. Observable: reply carries `not_disposition`; `$LAST` unchanged for code 23.
- **Disposal with a pin keeps the hold.** `SAY 'a colmeia 23 foi vendida'` (active hive, no confirmation needed), then `SAY 'criar codigo 23'`. Observable: second reply carries `CodeTaken`; then `SAY 'confirmo liberar código 23'` releases it (`"released":true`) and `SAY 'criar codigo 23'` succeeds. Note that the created hive 23 is a second row with the same code.
- **Proof.** Save each reply XML, `$LAST` output before/after, count queries, log excerpt, and note OpenAI was stubbed.

## Gotchas

- The stub drives `release_colmeia_code` from keywords `liberar código`, `liberar o código`, `libere o código`, `código liberado`; `confirmo` in the same message adds `confirmed=true`. These branches run before the `vendida`/`perdida` keyword branches, otherwise the text would be read as a status update.
- Release is two turns by design: the first never mutates. Each turn is a fresh stub decision from the latest user text only.
- Release only affects the pin: status stays `vendida`/`perdida`, rows and history stay, and default counts already excluded these statuses either way.
- Once a code has been reused, a second (active) hive shares it and code resolution prefers the active one, so a later `liberar código N` answers `not_disposition`; do not repeat releases on a reused code in the same run.
- Seeded keys (codes 21–24) are not cleaned automatically; use a fresh DB or distinct codes for a re-run, since reuse checks depend on prior rows.
- Without the stub (or real OpenAI) the agent falls back and none of this is exercised.
