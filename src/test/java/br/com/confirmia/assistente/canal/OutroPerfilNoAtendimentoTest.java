package br.com.confirmia.assistente.canal;

import org.springframework.test.context.TestPropertySource;

/** CA08.6 no ATENDIMENTO: o canal de uma instância sem o prefixo atend- não faz pedido. */
@TestPropertySource(properties = { "assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste" })
class OutroPerfilNoAtendimentoTest extends OutroPerfilBase {
}
