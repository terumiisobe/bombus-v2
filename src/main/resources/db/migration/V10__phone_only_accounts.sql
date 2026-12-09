-- Irreversible column drops. Back up before deploy. See D-13 for the pre-deploy count.
DELETE FROM sessao_chat WHERE usuario_whatsapp_id IN
  (SELECT id FROM usuario_whatsapp WHERE active = FALSE);
DELETE FROM usuario_whatsapp WHERE active = FALSE;
ALTER TABLE usuario_whatsapp DROP COLUMN active;
ALTER TABLE usuario DROP COLUMN email;            -- its UNIQUE goes with it
ALTER TABLE usuario DROP COLUMN password_hash;
ALTER TABLE usuario ADD COLUMN nome VARCHAR(100);
COMMENT ON COLUMN usuario.nome IS 'Name given at WhatsApp registration. NULL for accounts created before V10.';
COMMENT ON TABLE usuario_whatsapp IS 'A row means the phone is linked to the usuario. Unlinking/blocking = deleting the row.';
ALTER TABLE meliponario ALTER COLUMN address DROP NOT NULL;
COMMENT ON COLUMN meliponario.address IS 'Free-text address. NULL when not collected (WhatsApp onboarding does not ask for it).';
