package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.SmartLifecycle;

/**
 * Achados do revisor na subida da 12b (testes vermelhos, sem correção de produção). A subida real recebe as variáveis de ambiente com o
 * NOME delas (ATENDIMENTO_LLM_CONCORRENCIA, ATENDIMENTO_LLM_MODO); aqui entram como argumento com o mesmo nome (o placeholder do
 * application.properties as resolve como resolveria a variável de ambiente), nunca pela propriedade interna.
 */
@Timeout(240)
@org.junit.jupiter.api.extension.ExtendWith(br.com.confirmia.assistente.base.teste.ClienteDoTeste.class)
class AchadosDaSubidaDoRevisorTest {

	// port: endpoint.py:94-113 (ler_concorrencia(os.environ["ATENDIMENTO_LLM_CONCORRENCIA"]) na importação: valor inválido derruba a subida)
	@ParameterizedTest
	@ValueSource(strings = {"0", "51", "abc"})
	void ca12_26_atendimento_llm_concorrencia_invalida_do_ambiente_derruba_a_subida(String valor) {
		assertThatThrownBy(() -> SubidaDoAtendimento.subir("ATENDIMENTO", "--ATENDIMENTO_LLM_CONCORRENCIA=" + valor)).satisfies(
				e -> assertThat(SubidaDoAtendimento.pilha(e)).contains("ATENDIMENTO_LLM_CONCORRENCIA precisa ser um número de 1 a 50"));
	}

	// port: endpoint.py:112 (ATENDIMENTO_LLM_CONCORRENCIA=30 vale 30)
	@Test
	void ca12_26_atendimento_llm_concorrencia_valida_do_ambiente_chega_ao_provedor() {
		try (var ctx = SubidaDoAtendimento.subir("ATENDIMENTO", "--ATENDIMENTO_LLM_CONCORRENCIA=30")) {
			assertThat(ctx.getBean(ProvedorDoAtendimento.class).concorrencia()).isEqualTo(30);
		}
	}

	// port: endpoint.py:112-113 (a faixa depende de ATENDIMENTO_LLM_MODO=gateway: até 500)
	@Test
	void ca12_26_atendimento_llm_modo_gateway_do_ambiente_muda_a_faixa_da_concorrencia() {
		assertThatThrownBy(() -> SubidaDoAtendimento.subir("ATENDIMENTO", "--ATENDIMENTO_LLM_MODO=gateway",
				"--ATENDIMENTO_LLM_CONCORRENCIA=501")).satisfies(e -> assertThat(SubidaDoAtendimento.pilha(e)).contains(
						"ATENDIMENTO_LLM_CONCORRENCIA precisa ser um número de 1 a 500 com ATENDIMENTO_LLM_MODO=gateway"));
	}

	// port: main.py:149 e agendador.py:834-838 (a recuperação termina antes da primeira requisição). Fases do SmartLifecycle: começam em
	// ordem crescente, então o Agendador (recuperação no start) só antecede o aceite de webhooks se a sua fase for MENOR que a do Tomcat.
	@Test
	void ca12_35_a_recuperacao_do_agendador_comeca_antes_de_o_servidor_aceitar_requisicoes() {
		try (var ctx = SubidaDoAtendimento.subir("ATENDIMENTO")) {
			var ciclos = ctx.getBeansOfType(SmartLifecycle.class);
			var web = ciclos.values().stream().filter(l -> l.getClass().getSimpleName().contains("WebServerStartStop")).findFirst();
			assertThat(web).as("o ciclo de vida do servidor web").isPresent();
			var agendador = ctx.getBean(Agendador.class);
			assertThat(agendador.getPhase()).as("fase do Agendador (recupera no start) deve ser menor que a do servidor web (aceita webhooks)")
					.isLessThan(web.get().getPhase());
		}
	}
}
