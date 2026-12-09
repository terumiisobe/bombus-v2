package com.bombus.config

import com.bombus.chatbot.application.ChatSessionProperties
import com.bombus.chatbot.adapter.outbound.resource.ClasspathOnboardingKnowledgeAdapter
import com.bombus.chatbot.application.ChatbotAgentProperties
import com.bombus.chatbot.application.ChatbotOnboardingProperties
import com.bombus.chatbot.application.port.outbound.OnboardingKnowledgePort
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Clock

@Configuration
@EnableConfigurationProperties(ChatSessionProperties::class, ChatbotAgentProperties::class, ChatbotOnboardingProperties::class)
class ChatbotConfig {

    @Bean
    fun clock(): Clock = Clock.systemUTC()

    @Bean
    fun onboardingKnowledge(properties: ChatbotOnboardingProperties): OnboardingKnowledgePort =
        ClasspathOnboardingKnowledgeAdapter(properties.knowledgePath)
}
