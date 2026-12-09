package com.bombus.chatbot.application

import com.bombus.chatbot.application.port.inbound.RegisteredAccount
import com.bombus.chatbot.domain.PhoneNumber
import com.bombus.chatbot.domain.RegistrationDraft
import java.time.Instant

/** Mutable state of one prospect turn, filled in by the onboarding tool executor. */
class OnboardingTurn(
    val phone: PhoneNumber,
    val now: Instant,
    val userText: String,
    val sessionExpiresAt: Instant,
    /** As loaded at the start of the turn; never mutated. */
    val loadedDraft: RegistrationDraft?,
) {
    /** What the end-of-turn save persists. */
    var draft: RegistrationDraft? = loadedDraft
    var registered: RegisteredAccount? = null
    var alreadyRegistered: Boolean = false
}

/** Deletes the onboarding row of [phone] in its own short transaction. */
fun interface OnboardingRowDiscarder {
    fun discard(phone: PhoneNumber)
}
