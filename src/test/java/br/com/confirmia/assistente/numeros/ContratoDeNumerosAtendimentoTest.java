package br.com.confirmia.assistente.numeros;

import org.springframework.test.context.TestPropertySource;

/** CA02.16 contra docs/contrato/openapi-python-atendimento.json. */
@TestPropertySource(properties = { "assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste" })
class ContratoDeNumerosAtendimentoTest extends ContratoDeNumerosBase {
}
