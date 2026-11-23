package br.com.confirmia.assistente.atendimento.assistente;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.agentes.PonteDaAssistente;

/**
 * CA17.10 (prazo total, D3): com o prazo de teste de 50 ms (PrazosDaAssistente, só no profile test: a propriedade
 * assistente.atendimento.assistente-prazo-total) e a falsa calada, a resposta é "... o prazo de 0.05 s terminou." (o texto do Python
 * imprime o PRAZO_TOTAL_S: 0.05) e o log tem "falha na análise (TimeoutError)". A produção usa 90 s (constante). Porte de
 * test_ca42_8_prazo_total_estourado_vira_resposta_legivel_gravada.
 */
@TestPropertySource(properties = "assistente.atendimento.assistente-prazo-total=PT0.05S")
class PrazoTotalCurtoTest extends BaseDaAssistente {

	// port: test_spec42_assistente.py::test_ca42_8_prazo_total_estourado_vira_resposta_legivel_gravada
	@Test
	void ca17_10_prazo_total_estourado_vira_resposta_legivel_gravada_e_o_log_so_tem_o_tipo() {
		roteiro(PonteDaAssistente.silencio());
		var r = perguntarOk("pergunta-que-nao-vai-ao-log");
		assertThat(r.path("resposta").asString()).isEqualTo("Não consegui terminar a análise: o prazo de 0.05 s terminou.");
		assertThat(linhas().get(1).get("texto")).isEqualTo(r.path("resposta").asString());
		assertThat(logs.tem("ERROR", "falha na análise (TimeoutError)")).isTrue();
		assertThat(logs.tudo()).doesNotContain("pergunta-que-nao-vai-ao-log");
		assertThat(chamadas()).hasSize(1);
	}
}
