package com.bombus.chatbot.domain

import java.time.Instant

/** A registration proposed to the prospect and awaiting their confirmation. */
data class RegistrationDraft(val registration: ProspectRegistration, val proposedAt: Instant)
