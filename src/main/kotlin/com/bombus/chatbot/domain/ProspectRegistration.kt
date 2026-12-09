package com.bombus.chatbot.domain

import com.bombus.chatbot.domain.AccountRegistrationError.Field

/** Normalised, validated registration data of a prospect: their name and first meliponário name. */
data class ProspectRegistration(val nome: String, val meliponarioNome: String) {

    /** Equal ignoring case. */
    fun sameAs(other: ProspectRegistration): Boolean =
        nome.equals(other.nome, ignoreCase = true) &&
            meliponarioNome.equals(other.meliponarioNome, ignoreCase = true)

    companion object {
        const val NOME_MAX = 100
        const val MELIPONARIO_NOME_MAX = 50
        private val WHITESPACE = Regex("\\s+")

        /** Trims and collapses whitespace, then validates lengths; throws [AccountRegistrationError.InvalidField]. */
        fun of(rawNome: String, rawMeliponarioNome: String): ProspectRegistration =
            ProspectRegistration(
                nome = normalise(rawNome, Field.NOME, NOME_MAX),
                meliponarioNome = normalise(rawMeliponarioNome, Field.MELIPONARIO_NOME, MELIPONARIO_NOME_MAX),
            )

        private fun normalise(raw: String, field: Field, max: Int): String {
            val value = raw.trim().replace(WHITESPACE, " ")
            if (value.isEmpty() || value.length > max) throw AccountRegistrationError.InvalidField(field, max)
            return value
        }
    }
}
