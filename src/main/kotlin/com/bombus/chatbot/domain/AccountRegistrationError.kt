package com.bombus.chatbot.domain

/** Failures while registering a new WhatsApp account. */
sealed class AccountRegistrationError(message: String) : RuntimeException(message) {

    enum class Field { NOME, MELIPONARIO_NOME }

    /** [field] is blank after normalisation or longer than [maxLength]. */
    class InvalidField(val field: Field, val maxLength: Int) :
        AccountRegistrationError("Invalid $field: must be 1..$maxLength characters")

    class PhoneAlreadyRegistered : AccountRegistrationError("Phone already has a WhatsApp link")
}
