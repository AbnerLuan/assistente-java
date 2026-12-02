package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import br.com.confirmia.assistente.agenda.PropriedadesDaAgenda;

/** CAG1.17 (subida): {@code assistente.agenda.retencao-dias} fora de 30 a 3650 derruba a subida sem citar o valor; 30, 3650 e o padrão (365) sobem. */
class PrazoDaRetencaoDaAgendaTest {

	@Configuration
	@EnableConfigurationProperties(PropriedadesDaAgenda.class)
	static class SoAsPropriedades {
	}

	@Test
	void cag1_17_prazo_fora_de_30_a_3650_derruba_a_subida_sem_citar_o_valor() {
		var executor = new ApplicationContextRunner().withUserConfiguration(SoAsPropriedades.class);
		for (String valor : List.of("29", "3651", "0", "-7", "abc")) {
			executor.withPropertyValues("assistente.agenda.retencao-dias=" + valor).run(contexto -> {
				assertThat(contexto).hasFailed();
				var mensagens = new StringBuilder();
				for (Throwable t = contexto.getStartupFailure(); t != null; t = t.getCause()) {
					mensagens.append(t.getMessage()).append('\n');
				}
				assertThat(mensagens.toString()).as("a subida não cita o valor " + valor).doesNotContain("[" + valor + "]").doesNotContain("\"" + valor + "\"")
						.doesNotContain(": " + valor + "\n");
			});
		}
		executor.withPropertyValues("assistente.agenda.retencao-dias=30")
				.run(contexto -> assertThat(contexto.getBean(PropriedadesDaAgenda.class).retencaoDias()).isEqualTo(30));
		executor.withPropertyValues("assistente.agenda.retencao-dias=3650")
				.run(contexto -> assertThat(contexto.getBean(PropriedadesDaAgenda.class).retencaoDias()).isEqualTo(3650));
		executor.run(contexto -> assertThat(contexto.getBean(PropriedadesDaAgenda.class).retencaoDias()).isEqualTo(365));
	}
}
