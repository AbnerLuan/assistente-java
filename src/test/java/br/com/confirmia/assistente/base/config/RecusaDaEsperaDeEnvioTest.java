package br.com.confirmia.assistente.base.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/**
 * Spec 19a, D5 (CA19.2): a subida recusa uma {@code espera-envio-no-desligamento} maior que o prazo do agendador menos 5 s (15 s), citando
 * o nome da propriedade. Só vale no perfil ATENDIMENTO, o único que lê a propriedade.
 */
class RecusaDaEsperaDeEnvioTest {

	private static final String ESPERA = "assistente.atendimento.espera-envio-no-desligamento";

	private final ApplicationContextRunner runner = new ApplicationContextRunner()
			.withUserConfiguration(PrazosDoDesligamento.PrazosPorFase.class);

	@Test
	void ca19_2_a_espera_de_16_s_derruba_a_subida_citando_a_propriedade() {
		runner.withPropertyValues("assistente.perfil=ATENDIMENTO", ESPERA + "=16s").run(contexto -> {
			assertThat(contexto).hasFailed();
			assertThat(contexto.getStartupFailure()).hasStackTraceContaining("espera-envio-no-desligamento");
		});
	}

	@Test
	void ca19_2_a_espera_de_15_s_ou_menos_ou_ausente_sobe() {
		for (String espera : new String[]{"15s", "1s", "PT10S"}) {
			runner.withPropertyValues("assistente.perfil=ATENDIMENTO", ESPERA + "=" + espera)
					.run(contexto -> assertThat(contexto).hasNotFailed());
		}
		runner.withPropertyValues("assistente.perfil=ATENDIMENTO").run(contexto -> assertThat(contexto).hasNotFailed());
	}

	@Test
	void ca19_2_no_pessoal_a_propriedade_nao_e_lida() {
		runner.withPropertyValues("assistente.perfil=PESSOAL", ESPERA + "=16s").run(contexto -> assertThat(contexto).hasNotFailed());
	}
}
