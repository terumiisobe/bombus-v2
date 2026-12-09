package com.bombus.chatbot.application.port.inbound

import com.bombus.chatbot.domain.PhoneNumber

/** Driving port: one inbound turn from a number that has no account yet. Returns the reply text. */
interface HandleProspectMessageUseCase {

    fun handle(phone: PhoneNumber, message: IncomingMessage): String
}
