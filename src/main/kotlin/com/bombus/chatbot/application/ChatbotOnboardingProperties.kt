package com.bombus.chatbot.application

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.ZoneId

@ConfigurationProperties(prefix = "chatbot.onboarding")
data class ChatbotOnboardingProperties(
    val dailyMessageCap: Int = 30,
    val capZone: ZoneId = ZoneId.of("America/Sao_Paulo"),
    val capReachedReply: String = OnboardingReplies.CAP_REACHED,
    val fallbackReply: String = OnboardingReplies.PROSPECT_FALLBACK,
    val knowledgePath: String = "onboarding/conhecimento-bombus.md",
) {
    init {
        require(dailyMessageCap >= 1) { "chatbot.onboarding.daily-message-cap must be >= 1" }
    }
}
