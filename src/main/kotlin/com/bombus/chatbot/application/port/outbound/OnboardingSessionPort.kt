package com.bombus.chatbot.application.port.outbound

import com.bombus.chatbot.domain.ConversationContext
import com.bombus.chatbot.domain.PhoneNumber
import com.bombus.chatbot.domain.RegistrationDraft
import java.time.Instant
import java.time.LocalDate

/** Driven port for the onboarding state (conversation, draft, daily counter) of a number with no account. */
interface OnboardingSessionPort {

    /** Atomic upsert: count+1 when counter_day = [day], else counter_day = [day] and count = 1. Returns the new count. */
    fun incrementDailyCount(phone: PhoneNumber, day: LocalDate): Int

    fun load(phone: PhoneNumber): StoredOnboardingSession?

    /**
     * UPDATE-only: sets context, last_message_at, expires_at and draft (null clears it).
     * Returns false when no row exists (deleted meanwhile); never inserts.
     */
    fun updateTurn(command: SaveOnboardingSessionCommand): Boolean

    fun delete(phone: PhoneNumber)
}

data class StoredOnboardingSession(
    val context: ConversationContext,
    val expiresAt: Instant?,
    val draft: RegistrationDraft?,
)

data class SaveOnboardingSessionCommand(
    val phone: PhoneNumber,
    val context: ConversationContext,
    val lastMessageAt: Instant,
    val expiresAt: Instant,
    val draft: RegistrationDraft?,
)
