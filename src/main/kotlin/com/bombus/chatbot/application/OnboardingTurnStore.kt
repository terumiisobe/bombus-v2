package com.bombus.chatbot.application

import com.bombus.chatbot.application.port.outbound.OnboardingSessionPort
import com.bombus.chatbot.domain.PhoneNumber
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional

/**
 * Short transactions around the onboarding state. S12 only needs [discard] (it gives
 * [OnboardingToolExecutor] a bean to inject); S13 adds begin/saveTurn.
 */
@Component
class OnboardingTurnStore(private val sessions: OnboardingSessionPort) : OnboardingRowDiscarder {

    @Transactional
    override fun discard(phone: PhoneNumber) {
        sessions.delete(phone)
    }
}
