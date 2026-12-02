---
name: verify-bombus
description: "Drive bombus (Spring Boot WhatsApp/Twilio HTTP API) locally with curl + Twilio HMAC signatures — launch, doctor, prove webhook/health/map features, capture evidence. Use when verifying bombus behavior end-to-end without a web UI."
---

# Verify bombus

The canonical skill — scripts, feature map, and run/evidence directories — lives at `.cursor/skills/verify-bombus/` and is shared with Cursor. Don't copy it here; it would drift.

1. Read `.cursor/skills/verify-bombus/SKILL.md` in full and follow it exactly (launch → doctor → drive → evidence → cleanup).
2. Read `.cursor/skills/verify-bombus/features/README.md`, then the feature file(s) you are proving.
3. All paths in those files are repo-relative and correct as written (`.cursor/skills/verify-bombus/scripts/...`, `.../artifacts/<feature-id>/`).

If a feature recipe is missing for new behavior, add a feature file following the "Feature entry contract" in the features README and link it from the README's Features list.
