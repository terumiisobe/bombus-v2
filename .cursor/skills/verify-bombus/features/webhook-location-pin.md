# Webhook location pin

A linked customer shares their current WhatsApp location (a pin) and the bot records it as the GPS location of a hive they name in the message. The reply is only the hive code plus a check mark, with no coordinates echoed. A pin updates the registry; it is not a visit and does not change the hive status.

## Sub-features

- `record-pin` stores a new `localizacao` row for the named hive and replies `<code> ✅`.
- `append-only-latest-wins` keeps earlier pins and treats the latest row as current.
- `membership-scoped` refuses a hive in a yard the user is not a member of and stores nothing.
- `invalid-coordinates` rejects out-of-range coordinates and stores nothing.
- `unparseable-coordinates` treats non-numeric `Latitude`/`Longitude` as no location (plain text turn).
- `signed-location-fields` requires the location form fields to be covered by the signature.

## How to get to it (user POV)

- In WhatsApp the user attaches Location, "Send your current location", optionally typing the hive number in the caption.
- Locally, Twilio's form fields `Latitude` and `Longitude` (and optionally `Address`, `Label`) are added to a signed `POST /v1/whatsapp/webhook` with `post-webhook.sh --param Key=Value`.

## Driving it with curl

Preconditions:

- Doctor PASS; app has booted once. `BASE_URL`, `TWILIO_AUTH_TOKEN`, `TWILIO_PUBLIC_BASE_URL` exported from `meta.env`.
- App launched with `OPENAI_BASE_URL` pointing at `scripts/openai-stub.py` (e.g. `python3 .cursor/skills/verify-bombus/scripts/openai-stub.py 18099 &`, then `OPENAI_BASE_URL=http://127.0.0.1:18099/v1` in the launch env). The stub turns a message containing the `[localização WhatsApp]` marker into a `record_colmeia_location` call, taking the hive from `colmeia N` / `código N` in the caption (default code 1).
- Seed (`PSQL="docker exec -i bombus-postgres psql -U bombus_usr -d bombus -v ON_ERROR_STOP=1"`):

```bash
$PSQL <<'SQL'
INSERT INTO usuario (nome) SELECT 'verify-pin@example.com' WHERE NOT EXISTS (SELECT 1 FROM usuario WHERE nome = 'verify-pin@example.com');
INSERT INTO usuario (nome) SELECT 'verify-pin-other@example.com' WHERE NOT EXISTS (SELECT 1 FROM usuario WHERE nome = 'verify-pin-other@example.com');
INSERT INTO usuario_whatsapp (usuario_id, phone_number, display_name)
SELECT id, '+15550002222', 'Verify Pin' FROM usuario WHERE nome = 'verify-pin@example.com'
ON CONFLICT (phone_number) DO NOTHING;

DO $$
DECLARE
  me bigint := (SELECT id FROM usuario WHERE nome = 'verify-pin@example.com');
  other bigint := (SELECT id FROM usuario WHERE nome = 'verify-pin-other@example.com');
  my_yard bigint; other_yard bigint; hive bigint;
BEGIN
  INSERT INTO meliponario (name, address, owner_id) VALUES ('Verify Pin Yard', 'Rua das Abelhas 1', me) RETURNING id INTO my_yard;
  INSERT INTO meliponario_membro (usuario_id, meliponario_id) VALUES (me, my_yard);
  INSERT INTO colmeia (code, species_id, meliponario_id, start_date) VALUES (31, 1, my_yard, now()) RETURNING id INTO hive;
  INSERT INTO colmeia_status_historico (colmeia_id, status_id) VALUES (hive, (SELECT id FROM status_colmeia WHERE name = 'estavel'));

  INSERT INTO meliponario (name, address, owner_id) VALUES ('Verify Pin Other Yard', 'Rua das Abelhas 2', other) RETURNING id INTO other_yard;
  INSERT INTO meliponario_membro (usuario_id, meliponario_id) VALUES (other, other_yard);
  INSERT INTO colmeia (code, species_id, meliponario_id, start_date) VALUES (32, 1, other_yard, now()) RETURNING id INTO hive;
  INSERT INTO colmeia_status_historico (colmeia_id, status_id) VALUES (hive, (SELECT id FROM status_colmeia WHERE name = 'estavel'));
END $$;
SQL
```

- Helper for the proof query: `PINS="SELECT c.code, l.latitude, l.longitude, l.recorded_at FROM localizacao l JOIN colmeia c ON c.id = l.colmeia_id WHERE c.code IN (31,32) ORDER BY l.id"`.

- **Record a pin.** `.cursor/skills/verify-bombus/scripts/post-webhook.sh --from '+15550002222' --body 'colmeia 31' --param Latitude=-23.5505 --param Longitude=-46.6333 --out .cursor/skills/verify-bombus/artifacts/webhook-location-pin/record.xml --headers .cursor/skills/verify-bombus/artifacts/webhook-location-pin/record.headers.txt`. Observable: `HTTP 200`; TwiML `<Message>` contains `31 ✅` (stub echoes the tool result, which carries `"registered":true`) and no coordinates in the model-authored text beyond the raw tool echo; `$PSQL -c "$PINS"` shows one row for code 31 with `-23.550500 / -46.633300`. The status of hive 31 is unchanged and no new `colmeia_status_historico` row exists.
- **Latest pin wins.** Repeat with `--param Latitude=-23.5600 --param Longitude=-46.6400`. Observable: two rows for code 31, newest has the new coordinates (the map snapshot in `meliponario-map` would show it).
- **Pin without caption.** `post-webhook.sh --from '+15550002222' --body '' --param Latitude=-23.55 --param Longitude=-46.63`. Observable: `HTTP 200`; stub targets code 1 which the user does not have, so the reply carries `ColmeiaNotFound` and `$PINS` has no new row. This only proves the no-write path, not the real bot's "which hive?" question.
- **Hive of someone else.** Same as the first command with `--body 'colmeia 32'`. Observable: reply carries `ColmeiaNotFound`; no row for code 32.
- **Out-of-range coordinates.** `--body 'colmeia 31' --param Latitude=95 --param Longitude=-46.63`. Observable: reply carries `tool_error` with `latitude must be between`; no new row.
- **Non-numeric coordinates.** `--body 'colmeia 31' --param Latitude=abc --param Longitude=def`. Observable: `HTTP 200`, the stub's help blurb (no tool call), no new row.
- **Unsigned pin.** `curl -sS -o /dev/null -w '%{http_code}\n' -X POST "$BASE_URL/v1/whatsapp/webhook" -H 'Content-Type: application/x-www-form-urlencoded' --data 'From=whatsapp:%2B15550002222&Body=colmeia+31&Latitude=-23.55&Longitude=-46.63'`. Observable: `403`, no new row.
- **Proof.** Keep XML, headers, `$PINS` output before/after, and the log excerpt. Record that OpenAI was stubbed.

## Gotchas

- Pin with no hive named: the stub cannot prove the real bot asking which hive (it defaults to code 1); only the no-write path is checkable.
- `post-webhook.sh` sends and signs `--param` fields; Twilio signs every form field, so a pin posted by hand must go through it (or `sign-twilio.py` with the same `--param`s), otherwise you get `403`.
- Pass `--body ''` (not omitted) for a caption-less pin; Twilio sends an empty `Body` and the helper signs it.
- Needs the stub (or real OpenAI). With a disposable key and no stub, the agent falls back and no tool runs, which proves nothing about pins.
- The stub reads the hive from the caption; without `colmeia N` it falls back to code 1. The real model is instructed to ask which hive; that part is not provable with the stub.
- Locations are append-only; assert on row counts and latest row, not on updating one row.
- The user-visible reply is `<code> ✅` by design; coordinates must not be echoed by a real model. The stub echoes the raw tool JSON, so judge the no-echo rule only against a real model.
- A pin on a `perdida`/`vendida` hive is accepted and is what makes it hold its code; see `webhook-colmeia-code-release`.
