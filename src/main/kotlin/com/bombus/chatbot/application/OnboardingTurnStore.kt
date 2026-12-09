package com.bombus.chatbot.application

import com.bombus.chatbot.application.port.outbound.OnboardingSessionPort
import com.bombus.chatbot.application.port.outbound.SaveOnboardingSessionCommand
import com.bombus.chatbot.application.port.outbound.StoredOnboardingSession
import com.bombus.chatbot.domain.PhoneNumber
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDate

/** Result of the first short transaction of a prospect turn. */
data class TurnStart(val count: Int, val stored: StoredOnboardingSession?)

/**
 * The short transactions around the onboarding state. Each method is its own transaction so the
 * model call in between runs with no connection held.
 */
@Component
class OnboardingTurnStore(private val sessions: OnboardingSessionPort) : OnboardingRowDiscarder {

    /** tx1: bump the daily counter and read the stored state. */
    @Transactional
    fun begin(phone: PhoneNumber, day: LocalDate): TurnStart {
        val count = sessions.incrementDailyCount(phone, day)
        return TurnStart(count, sessions.load(phone))
    }

    /** tx4: UPDATE-only; false when the row was deleted meanwhile. */
    @Transactional
    fun saveTurn(command: SaveOnboardingSessionCommand): Boolean = sessions.updateTurn(command)

    /** tx3. */
    @Transactional
    override fun discard(phone: PhoneNumber) {
        sessions.delete(phone)
    }
}
