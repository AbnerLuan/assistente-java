package br.com.confirmia.assistente.painel;

import java.util.List;

import org.springframework.test.context.TestPropertySource;

/** CA05.3 / D8 no ATENDIMENTO: web_search e historico (sem lembretes nem central); só o destino MODULO. */
@TestPropertySource(properties = { "assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste" })
class OpcoesDoAtendimentoTest extends OpcoesBase {

	@Override
	protected List<String> ferramentasEsperadas() {
		return List.of("web_search", "historico");
	}

	@Override
	protected List<String> tiposEsperados() {
		return List.of("MODULO");
	}
}
