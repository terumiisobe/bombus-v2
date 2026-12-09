# Meliponário map snapshot

The map frontend reads `GET /v1/meliponarios/{id}` to draw one yard: farm name, free-text address, aggregate `updatedAt`, and the hives with code, pin (`lat`/`lng`), mapped status, `addedAt`, `lastInspection`, and optional `notes`. Only members of the yard can read it; everyone else gets a 404 that does not reveal whether the yard exists.

## Sub-features

- `member-read` returns 200 with `farmName`, `address`, `updatedAt`, `hives[]` for a caller who is a `meliponario_membro`.
- `non-member-404` returns 404 for an existing yard the caller does not belong to, identical to an unknown id.
- `unknown-id-404` returns 404 for an id that does not exist.
- `identity-401` rejects a missing or non-numeric `X-User-Id`: 401 intended, currently 403 (known bug, see `docs/open-issues.md`).
- `address-field` returns `address` as a string, or `null` when the yard has no address (the key is always present).
- `address-null` returns 200 with `"address":null` (key present, not omitted) for a member of a yard whose `meliponario.address` is NULL.
- `omit-removed-disposed` lists active hives (with or without a pin, `lat`/`lng` null when unpinned) and `perdida`/`vendida` hives only while they have a live pin; disposed hives never pinned or with a cleared pin are omitted.
- `status-mapping` returns English status strings (`developing`, `recovering`, `stable`, `lost`, `unknown`, `sold`).
- `cors-preflight` answers `OPTIONS` preflights for the allowed map origins and rejects others.

## How to get to it (user POV)

- The map frontend (local Vite `http://localhost:5173`, `http://localhost:3000`, or `https://bombus-frontend.onrender.com`) calls `GET /v1/meliponarios/{id}` with an interim `X-User-Id: <usuario.id>` header (no JWT yet).
- Locally the same path is exercised with plain `curl`; no Twilio signature is involved.

## Driving it with curl

Preconditions:

- Doctor PASS; app has booted once (Flyway tables exist). `BASE_URL` exported from `runs/<RUN_ID>/meta.env`.
- Seed (idempotent enough for one run; `psql` shorthand `PSQL="docker exec -i bombus-postgres psql -U bombus_usr -d bombus -v ON_ERROR_STOP=1"`):

```bash
$PSQL <<'SQL'
INSERT INTO usuario (nome) SELECT 'verify-map-member@example.com' WHERE NOT EXISTS (SELECT 1 FROM usuario WHERE nome = 'verify-map-member@example.com');
INSERT INTO usuario (nome) SELECT 'verify-map-outsider@example.com' WHERE NOT EXISTS (SELECT 1 FROM usuario WHERE nome = 'verify-map-outsider@example.com');

DO $$
DECLARE
  member_id bigint := (SELECT id FROM usuario WHERE nome = 'verify-map-member@example.com');
  yard bigint;
  hive bigint;
BEGIN
  INSERT INTO meliponario (name, address, owner_id)
  VALUES ('Verify Map Yard', 'Estrada do Mel 123, São Paulo - SP', member_id)
  RETURNING id INTO yard;
  INSERT INTO meliponario_membro (usuario_id, meliponario_id) VALUES (member_id, yard);

  -- 11: estavel with pin and note -> included, "stable"
  INSERT INTO colmeia (code, species_id, meliponario_id, start_date) VALUES (11, 1, yard, now() - interval '90 days') RETURNING id INTO hive;
  INSERT INTO colmeia_status_historico (colmeia_id, status_id, recorded_at, note)
    VALUES (hive, (SELECT id FROM status_colmeia WHERE name = 'estavel'), now() - interval '2 days', 'Trocar o fundo.');
  INSERT INTO localizacao (colmeia_id, latitude, longitude, recorded_at) VALUES (hive, -23.9478, -46.9866, now() - interval '30 days');

  -- 12: desenvolvendo without pin -> included with null lat/lng
  INSERT INTO colmeia (code, species_id, meliponario_id, start_date) VALUES (12, 1, yard, now() - interval '10 days') RETURNING id INTO hive;
  INSERT INTO colmeia_status_historico (colmeia_id, status_id, recorded_at)
    VALUES (hive, (SELECT id FROM status_colmeia WHERE name = 'desenvolvendo'), now() - interval '10 days');

  -- 13: vendida with live pin -> included, "sold"
  INSERT INTO colmeia (code, species_id, meliponario_id, start_date) VALUES (13, 1, yard, now() - interval '200 days') RETURNING id INTO hive;
  INSERT INTO colmeia_status_historico (colmeia_id, status_id, recorded_at)
    VALUES (hive, (SELECT id FROM status_colmeia WHERE name = 'vendida'), now() - interval '5 days');
  INSERT INTO localizacao (colmeia_id, latitude, longitude, recorded_at) VALUES (hive, -23.95, -46.99, now() - interval '100 days');

  -- 14: perdida never pinned -> omitted
  INSERT INTO colmeia (code, species_id, meliponario_id, start_date) VALUES (14, 1, yard, now() - interval '200 days') RETURNING id INTO hive;
  INSERT INTO colmeia_status_historico (colmeia_id, status_id, recorded_at)
    VALUES (hive, (SELECT id FROM status_colmeia WHERE name = 'perdida'), now() - interval '5 days');

  -- 15: vendida whose pin was cleared (NULL/NULL event is the latest row) -> omitted
  INSERT INTO colmeia (code, species_id, meliponario_id, start_date) VALUES (15, 1, yard, now() - interval '200 days') RETURNING id INTO hive;
  INSERT INTO colmeia_status_historico (colmeia_id, status_id, recorded_at)
    VALUES (hive, (SELECT id FROM status_colmeia WHERE name = 'vendida'), now() - interval '5 days');
  INSERT INTO localizacao (colmeia_id, latitude, longitude, recorded_at) VALUES (hive, -23.96, -46.97, now() - interval '100 days');
  INSERT INTO localizacao (colmeia_id, latitude, longitude, recorded_at) VALUES (hive, NULL, NULL, now() - interval '1 day');
END $$;

-- address-null: yard with NULL address, member row, no hives
DO $$
DECLARE
  member_id bigint := (SELECT id FROM usuario WHERE nome = 'verify-map-member@example.com');
  yard bigint;
BEGIN
  INSERT INTO meliponario (name, address, owner_id)
  VALUES ('Verify Map Yard Sem Endereço', NULL, member_id)
  RETURNING id INTO yard;
  INSERT INTO meliponario_membro (usuario_id, meliponario_id) VALUES (member_id, yard);
END $$;
SQL

NOENDERECO_ID=$($PSQL -At -c "SELECT id FROM meliponario WHERE name = 'Verify Map Yard Sem Endereço' ORDER BY id DESC LIMIT 1")
YARD_ID=$($PSQL -At -c "SELECT id FROM meliponario WHERE name = 'Verify Map Yard' ORDER BY id DESC LIMIT 1")
MEMBER_ID=$($PSQL -At -c "SELECT id FROM usuario WHERE nome = 'verify-map-member@example.com'")
OUTSIDER_ID=$($PSQL -At -c "SELECT id FROM usuario WHERE nome = 'verify-map-outsider@example.com'")
```

- **Member read.** `curl -sS -i -H "X-User-Id: $MEMBER_ID" "$BASE_URL/v1/meliponarios/$YARD_ID" | tee .cursor/skills/verify-bombus/artifacts/meliponario-map/member.txt`. Observable: `HTTP/1.1 200`; JSON `farmName` `Verify Map Yard`, `address` `Estrada do Mel 123, São Paulo - SP`, `hives[].code` exactly `["11","12","13"]` in that order; code `11` has `status` `stable`, `lat` `-23.9478`, `lng` `-46.9866`, `notes` `Trocar o fundo.`; code `12` has `lat`/`lng` `null` and no `notes` key; code `13` has `status` `sold`. Codes `14` and `15` are absent.
- **Address null.** `curl -sS -i -H "X-User-Id: $MEMBER_ID" "$BASE_URL/v1/meliponarios/$NOENDERECO_ID" | tee .cursor/skills/verify-bombus/artifacts/meliponario-map/address-null.txt`. Observable: `HTTP/1.1 200`; JSON `farmName` `Verify Map Yard Sem Endereço`, `"address":null` literally present in the body (key not omitted), `hives` `[]`. Also check `curl -sS "$BASE_URL/v1/api-docs" | jq .components.schemas.MeliponarioMapResponse.properties.address`: the document is OpenAPI 3.1, so nullable shows as `"type": ["string", "null"]` (the 3.0-style `nullable: true` is not emitted).
- **Non-member.** `curl -sS -i -H "X-User-Id: $OUTSIDER_ID" "$BASE_URL/v1/meliponarios/$YARD_ID"`. Observable: `404` problem+json with detail `Meliponário not found`, no hive data.
- **Unknown id.** `curl -sS -i -H "X-User-Id: $MEMBER_ID" "$BASE_URL/v1/meliponarios/999999"`. Observable: `404`, same body shape as the non-member case.
- **Missing / invalid identity.** `curl -sS -i "$BASE_URL/v1/meliponarios/$YARD_ID"` and `curl -sS -i -H 'X-User-Id: abc' "$BASE_URL/v1/meliponarios/$YARD_ID"`. Observable: 401 intended; currently `403` for both (known bug, see `docs/open-issues.md`). Record the actual status; a 4xx with no hive data passes the no-leak check either way.
- **Removed-disposed transition (optional).** Clear the pin of code 13: `$PSQL -c "INSERT INTO localizacao (colmeia_id, latitude, longitude) SELECT id, NULL, NULL FROM colmeia WHERE meliponario_id = $YARD_ID AND code = 13"`, repeat the member read. Observable: `hives[].code` is now `["11","12"]`.
- **CORS preflight, allowed origins.** For each of `http://localhost:5173`, `http://localhost:3000`, `https://bombus-frontend.onrender.com`: `curl -sS -i -X OPTIONS -H "Origin: $ORIGIN" -H 'Access-Control-Request-Method: GET' -H 'Access-Control-Request-Headers: X-User-Id' "$BASE_URL/v1/meliponarios/$YARD_ID"`. Observable: `200`, `Access-Control-Allow-Origin: $ORIGIN`, `Access-Control-Allow-Methods` containing `GET`, `Access-Control-Allow-Headers` containing `X-User-Id`, no `Access-Control-Allow-Credentials`.
- **CORS on the real GET.** Repeat the member read with `-H 'Origin: http://localhost:5173'`. Observable: `200` plus `Access-Control-Allow-Origin: http://localhost:5173`.
- **CORS rejections.** Preflight with `-H 'Origin: https://evil.example'` and, separately, with allowed origin but `Access-Control-Request-Method: POST`. Observable: `403` (`Invalid CORS request`) for both.
- **Proof.** Save headers + bodies under `artifacts/meliponario-map/`, the seed SQL transcript, and the log excerpt for the requests.

## Gotchas

- Missing/invalid `X-User-Id` is meant to be 401 but the live app most likely answers 403 (error dispatch hits the deny-all `/error` rule). Report the status you observe instead of failing the run on 401.
- Identity is the interim `X-User-Id` header holding `usuario.id`, not a phone number and not a Twilio signature; `post-webhook.sh` does not apply here.
- Access is `meliponario_membro` only. A yard `owner_id` without a membership row is a 404, so seed the membership row explicitly (the V6 backfill ran at migration time, not for later inserts).
- The seed creates no `usuario_whatsapp` link; add one (see `webhook-linked-help.md`) before a chat/count run.
- `meliponario.address` is nullable since V10; the API always emits the `address` key (`null` when absent), never omits it.
- A yard whose hives are all removed disposed ones still returns 200 with `hives: []`, not 404.
- Preflight rejections come from CORS handling, not the controller, so they are `403` with a plain body; do not expect problem+json.
- CORS is scoped to `/v1/meliponarios/**` only; the webhook path is intentionally not CORS-enabled. `curl` ignores CORS, so assert on response headers, not browser behavior.
- Pins and clear events are append-only rows; the current state is the latest row by `recorded_at`, then `id`. Give seeded clear events a later `recorded_at` than the pin.
