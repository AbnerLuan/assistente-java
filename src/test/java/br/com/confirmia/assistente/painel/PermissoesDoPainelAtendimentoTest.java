package br.com.confirmia.assistente.painel;

import org.springframework.test.context.TestPropertySource;

/**
 * CA05.13 no ATENDIMENTO: agentes e serviços só do dono (403 {@code agentes}/{@code servicos} para usuário, mesmo com a
 * linha de permissão gravada); status, opções, docs e as conversas do agente seguem o catálogo.
 */
@TestPropertySource(properties = { "assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste" })
class PermissoesDoPainelAtendimentoTest extends PermissoesDoPainelBase {
}
