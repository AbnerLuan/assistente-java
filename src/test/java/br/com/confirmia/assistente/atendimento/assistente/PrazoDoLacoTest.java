package br.com.confirmia.assistente.atendimento.assistente;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.agentes.PonteDaAssistente;

/** CA17.10: o prazo cobre o laço inteiro, não só uma chamada (prazo de 100 ms e cada tool_use atrasado 40 ms). */
@TestPropertySource(properties = "assistente.atendimento.assistente-prazo-total=PT0.1S")
class PrazoDoLacoTest extends BaseDaAssistente {

	// port: test_spec42_assistente.py::test_ca42_8_prazo_cobre_o_laco_inteiro_nao_so_uma_chamada
	@Test
	void ca17_10_prazo_cobre_o_laco_inteiro_e_para_antes_da_8a_chamada() {
		PonteDaAssistente.repetir(8, PonteDaAssistente.ferramenta("estado_numeros", Map.of(), "x").atrasada(40));
		var r = perguntarOk("oi");
		assertThat(r.path("resposta").asString()).startsWith("Não consegui terminar a análise: o prazo de 0.1 s terminou.");
		assertThat(chamadas().size()).isLessThan(8);
	}
}
