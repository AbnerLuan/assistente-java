package br.com.confirmia.assistente.conversas;

import org.springframework.test.context.TestPropertySource;

/** CA06.19 contra {@code docs/contrato/openapi-python-atendimento.json}: as rotas existem nos dois perfis. */
@TestPropertySource(properties = { "assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste" })
class ContratoDeConversasAtendimentoTest extends ContratoDeConversasBase {
}
