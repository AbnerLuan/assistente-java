package br.com.confirmia.assistente.atendimento;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.test.context.TestPropertySource;

/** CAG1.10 (b), cenário 2: a chave geral desligada, mesmo com a função ligada no banco para o cliente. */
@TestPropertySource(properties = "assistente.agenda.ativo=false")
class AtendimentoComAChaveDaAgendaDesligadaTest extends BaseDoAtendimentoSemAgenda {

	@BeforeEach
	void ligarAFuncao() {
		ligarAFuncaoNoBanco();
	}
}
