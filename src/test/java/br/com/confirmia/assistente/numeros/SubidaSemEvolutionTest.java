package br.com.confirmia.assistente.numeros;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.junit.jupiter.api.extension.ExtendWith;

/**
 * CA25.4: EVOLUTION_URL ou EVOLUTION_KEY sem valor (o ${...} fica literal no binder) continuam derrubando a subida, sem o valor na
 * mensagem nem no log.
 */
@Timeout(180)
@ExtendWith(OutputCaptureExtension.class)
class SubidaSemEvolutionTest {

	private static Map<String, String> props(String... pares) {
		var m = new LinkedHashMap<String, String>();
		for (int i = 0; i < pares.length; i += 2) {
			m.put(pares[i], pares[i + 1]);
		}
		return m;
	}

	private static String mensagens(Throwable e) {
		var sb = new StringBuilder();
		for (Throwable t = e; t != null; t = t.getCause()) {
			sb.append(t.getMessage()).append('\n');
		}
		return sb.toString();
	}

	@Test
	void ca25_4_evolution_url_sem_valor_derruba_a_subida(CapturedOutput saida) {
		String valor = "${EVOLUTION_URL_SINTETICA_AUSENTE_7c1}";
		assertThatThrownBy(() -> SubidaDaAplicacaoTest.subir(props("assistente.evolution-url", valor)))
				.satisfies(e -> assertThat(mensagens(e)).contains("evolution-url").doesNotContain("EVOLUTION_URL_SINTETICA_AUSENTE_7c1"));
		assertThat(saida.getAll()).doesNotContain("EVOLUTION_URL_SINTETICA_AUSENTE_7c1");
	}

	@Test
	void ca25_4_evolution_key_sem_valor_derruba_a_subida(CapturedOutput saida) {
		String valor = "${EVOLUTION_KEY_SINTETICA_AUSENTE_7c1}";
		assertThatThrownBy(() -> SubidaDaAplicacaoTest.subir(props("assistente.evolution-key", valor)))
				.satisfies(e -> assertThat(mensagens(e)).contains("evolution-key").doesNotContain("EVOLUTION_KEY_SINTETICA_AUSENTE_7c1"));
		assertThat(saida.getAll()).doesNotContain("EVOLUTION_KEY_SINTETICA_AUSENTE_7c1");
	}

	@Test
	void ca25_4_com_url_e_chave_resolvidas_sobe() {
		try (var ctx = SubidaDaAplicacaoTest.subir(props("assistente.evolution-url", "http://127.0.0.1:1/", "assistente.evolution-key",
				"chave-sintetica"))) {
			assertThat(ctx.isActive()).isTrue();
			assertThat(ctx.getBean(NumerosProperties.class).urlDaEvolution()).isEqualTo("http://127.0.0.1:1");
		}
	}
}
