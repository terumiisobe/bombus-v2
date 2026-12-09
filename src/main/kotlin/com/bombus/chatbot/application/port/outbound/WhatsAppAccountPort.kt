package com.bombus.chatbot.application.port.outbound

import com.bombus.chatbot.domain.Customer
import com.bombus.chatbot.domain.PhoneNumber

/** Driven (outbound) port: creates a phone-only account. */
interface WhatsAppAccountPort {

    /**
     * Inserts usuario(nome) RETURNING id, then usuario_whatsapp(usuario_id, phone_number,
     * display_name NULL) ON CONFLICT (phone_number) DO NOTHING RETURNING id.
     *
     * When the phone is already linked no row is returned and [com.bombus.chatbot.domain.AccountRegistrationError.PhoneAlreadyRegistered]
     * is thrown. The usuario row has already been inserted by then; it is NOT deleted here.
     * The caller's transaction rollback undoes it, so this must run inside a transaction.
     */
    fun createAccount(nome: String, phone: PhoneNumber): Customer
}
