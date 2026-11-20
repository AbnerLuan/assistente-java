package br.com.confirmia.assistente.conversas;

import org.springframework.test.context.TestPropertySource;

/**
 * CA06.17 no ATENDIMENTO: custos e admins só do dono (403 com o nome da função para usuário, mesmo com a linha gravada);
 * cadastro e destino de conversa só do dono (403 {@code master} para o usuário com conversas editar).
 */
@TestPropertySource(properties = { "assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste" })
class PermissoesDeConversasAtendimentoTest extends PermissoesDeConversasBase {
}
