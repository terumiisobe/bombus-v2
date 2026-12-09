package com.bombus.chatbot.application

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.ZoneId

class ChatbotOnboardingPropertiesTest {

    @Test
    fun `defaults match the plan`() {
        val p = ChatbotOnboardingProperties()

        assertThat(p.dailyMessageCap).isEqualTo(30)
        assertThat(p.capZone).isEqualTo(ZoneId.of("America/Sao_Paulo"))
        assertThat(p.capReachedReply).isEqualTo(OnboardingReplies.CAP_REACHED)
        assertThat(p.fallbackReply).isEqualTo(OnboardingReplies.PROSPECT_FALLBACK)
        assertThat(p.knowledgePath).isEqualTo("onboarding/conhecimento-bombus.md")
    }

    @Test
    fun `a cap below one is rejected`() {
        assertThatThrownBy { ChatbotOnboardingProperties(dailyMessageCap = 0) }
            .isInstanceOf(IllegalArgumentException::class.java)
        assertThat(ChatbotOnboardingProperties(dailyMessageCap = 1).dailyMessageCap).isEqualTo(1)
    }
}
