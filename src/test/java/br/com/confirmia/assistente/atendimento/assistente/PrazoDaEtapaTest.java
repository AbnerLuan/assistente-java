package br.com.confirmia.assistente.atendimento.assistente;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.agentes.PonteDaAssistente;

/**
 * CA17.10 (leitura além do prazo da etapa, D3): a leitura de cada chamada é de 90 s em produção; no profile test a propriedade
 * assistente.atendimento.assistente-leitura a encurta (sem dormir 90 s). A resposta é "... o prazo de 90 s terminou." (o texto do
 * Python usa o PRAZO_TOTAL_S, que continua 90) e o log tem o tipo APITimeoutError. Porte de [APITimeoutError] do
 * test_ca42_8_erro_da_api_vira_resposta_legivel_gravada_e_200.
 */
@TestPropertySource(properties = "assistente.atendimento.assistente-leitura=PT0.3S")
class PrazoDaEtapaTest extends BaseDaAssistente {

	// port: test_spec42_assistente.py::test_ca42_8_erro_da_api_vira_resposta_legivel_gravada_e_200[APITimeoutError]
	@Test
	void ca17_10_leitura_alem_do_prazo_da_etapa_vira_o_prazo_de_90_s_terminou() {
		roteiro(PonteDaAssistente.silencio(), PonteDaAssistente.silencio());
		var r = perguntarOk("pergunta-que-nao-vai-ao-log");
		assertThat(r.path("resposta").asString()).isEqualTo("Não consegui terminar a análise: o prazo de 90 s terminou.");
		assertThat(logs.tem("ERROR", "falha na análise (APITimeoutError)")).isTrue();
		assertThat(logs.tudo()).doesNotContain("pergunta-que-nao-vai-ao-log");
		assertThat(linhas().get(1).get("texto")).isEqualTo(r.path("resposta").asString());
	}
}
