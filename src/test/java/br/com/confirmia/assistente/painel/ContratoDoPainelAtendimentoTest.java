package br.com.confirmia.assistente.painel;

import org.springframework.test.context.TestPropertySource;

/** CA05.15 contra docs/contrato/openapi-python-atendimento.json. */
@TestPropertySource(properties = { "assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste" })
class ContratoDoPainelAtendimentoTest extends ContratoDoPainelBase {
}
