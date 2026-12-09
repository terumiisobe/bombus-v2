package com.bombus.chatbot.application

/** Fixed pt-BR plain-text replies of the onboarding flow. */
object OnboardingReplies {

    fun welcome(nome: String, meliponarioNome: String): String =
        "Pronto, $nome! Sua conta e o meliponário $meliponarioNome foram criados.\n" +
            "Por aqui você pode cadastrar colmeias, contar suas colmeias e registrar visitas técnicas.\n" +
            "Sugestão de ordem: primeiro cadastre suas colmeias, com a espécie e o código de cada uma. " +
            "Depois acompanhe as contagens, no total, por espécie ou por status. " +
            "Por fim, a cada visita técnica, registre o status da colmeia e, se quiser, uma observação.\n" +
            "Para começar, me diga a espécie e o código da sua primeira colmeia."

    const val ALREADY_REGISTERED =
        "Este número já tem uma conta no Bombus. Pode mandar sua próxima mensagem normalmente."

    const val CAP_REACHED =
        "Você chegou ao limite de mensagens de hoje para números sem conta. Tente de novo amanhã."

    const val PROSPECT_FALLBACK =
        "Desculpe, não consegui processar sua mensagem agora. Tente de novo em instantes."
}
