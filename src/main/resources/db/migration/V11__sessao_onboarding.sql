CREATE TABLE sessao_onboarding (
  phone_number           VARCHAR(20)  PRIMARY KEY,   -- E.164 with '+'
  conversation_context   JSONB        NOT NULL DEFAULT '[]'::jsonb,
  last_message_at        TIMESTAMPTZ,
  expires_at             TIMESTAMPTZ,                -- NULL = no conversation stored yet
  draft_nome             VARCHAR(100),
  draft_meliponario_nome VARCHAR(50),
  draft_proposed_at      TIMESTAMPTZ,
  counter_day            DATE         NOT NULL,      -- calendar day in chatbot.onboarding.cap-zone
  message_count          INT          NOT NULL,
  created_at             TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
  CONSTRAINT sessao_onboarding_draft_all_or_none CHECK (
    (draft_nome IS NULL AND draft_meliponario_nome IS NULL AND draft_proposed_at IS NULL)
    OR (draft_nome IS NOT NULL AND draft_meliponario_nome IS NOT NULL AND draft_proposed_at IS NOT NULL))
);

COMMENT ON TABLE sessao_onboarding IS 'WhatsApp onboarding state for numbers with no usuario_whatsapp row. Deleted on registration.';
