package br.com.confirmia.assistente.numeros.conexao;

import org.springframework.test.context.TestPropertySource;

/** CA07.23 contra docs/contrato/openapi-python-atendimento.json. */
@TestPropertySource(properties = { "assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste" })
class ContratoDaConexaoAtendimentoTest extends ContratoDaConexaoBase {
}
