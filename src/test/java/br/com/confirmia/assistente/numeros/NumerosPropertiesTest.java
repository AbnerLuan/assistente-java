package br.com.confirmia.assistente.numeros;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

/** CA25.4: os padrões, a normalização das URLs e a recusa de ${...} não resolvido em evolution-url e evolution-key. */
class NumerosPropertiesTest {

	private static NumerosProperties ligar(Map<String, String> props) {
		return new Binder(new MapConfigurationPropertySource(props)).bindOrCreate("assistente", NumerosProperties.class);
	}

	private static String mensagens(Throwable e) {
		var sb = new StringBuilder();
		for (Throwable t = e; t != null; t = t.getCause()) {
			sb.append(t.getClass().getName()).append(": ").append(t.getMessage()).append('\n');
		}
		return sb.toString();
	}

	@Test
	void ca25_4_sem_nenhuma_propriedade_os_padroes_sao_vazio_e_tarefas_de_fundo_ligadas() {
		var p = ligar(Map.of());
		assertThat(p.evolutionUrl()).isEmpty();
		assertThat(p.evolutionKey()).isEmpty();
		assertThat(p.urlDaEvolution()).isEmpty();
		assertThat(p.urlDoBot()).isEmpty();
		assertThat(p.urlDoHealthchecks()).isEmpty();
		assertThat(p.tarefasDeFundo()).isTrue();
	}

	@Test
	void ca25_4_tarefas_de_fundo_false_desliga() {
		assertThat(ligar(Map.of("assistente.numeros.tarefas-de-fundo", "false")).tarefasDeFundo()).isFalse();
		assertThat(ligar(Map.of("assistente.numeros.tarefas-de-fundo", "true")).tarefasDeFundo()).isTrue();
	}

	@ParameterizedTest
	@ValueSource(strings = {"http://127.0.0.1:1/", "http://127.0.0.1:1///", "http://127.0.0.1:1"})
	void ca25_4_a_url_da_evolution_perde_as_barras_finais(String url) {
		var p = ligar(Map.of("assistente.evolution-url", url, "assistente.evolution-key", "chave-sintetica"));
		assertThat(p.urlDaEvolution()).isEqualTo("http://127.0.0.1:1");
		assertThat(p.evolutionKey()).isEqualTo("chave-sintetica");
	}

	@Test
	void ca25_4_a_barra_do_meio_fica_e_so_a_final_sai() {
		var p = ligar(Map.of("assistente.evolution-url", "http://127.0.0.1:1/a//b//"));
		assertThat(p.urlDaEvolution()).isEqualTo("http://127.0.0.1:1/a//b");
	}

	@Test
	void ca25_4_so_barras_viram_vazio() {
		assertThat(ligar(Map.of("assistente.evolution-url", "///")).urlDaEvolution()).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(strings = {"http://127.0.0.1:1/", "  http://127.0.0.1:1/  ", "http://127.0.0.1:1//\t", "\n http://127.0.0.1:1"})
	void ca25_4_bot_e_healthchecks_perdem_espacos_das_pontas_e_barras_finais(String url) {
		var p = ligar(Map.of("assistente.bot-url-interna-url", url, "assistente.hc-numeros-url", url));
		assertThat(p.urlDoBot()).isEqualTo("http://127.0.0.1:1");
		assertThat(p.urlDoHealthchecks()).isEqualTo("http://127.0.0.1:1");
	}

	@Test
	void ca25_4_url_so_com_espacos_de_bot_e_healthchecks_vira_vazio() {
		var p = ligar(Map.of("assistente.bot-url-interna-url", "   ", "assistente.hc-numeros-url", " / "));
		assertThat(p.urlDoBot()).isEmpty();
		assertThat(p.urlDoHealthchecks()).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(strings = {"assistente.evolution-url", "assistente.evolution-key"})
	void ca25_4_placeholder_nao_resolvido_derruba_o_binding_sem_o_valor_na_mensagem(String chave) {
		String valor = "${VARIAVEL_SINTETICA_SEM_VALOR_9f3}";
		assertThatThrownBy(() -> ligar(Map.of(chave, valor))).satisfies(e -> {
			assertThat(mensagens(e)).contains(chave);
			assertThat(mensagens(e)).doesNotContain(valor).doesNotContain("VARIAVEL_SINTETICA_SEM_VALOR_9f3");
		});
	}

	@Test
	void ca25_4_placeholder_no_meio_do_valor_tambem_recusa_sem_vazar_o_resto() {
		String valor = "http://host-sintetico.example.com/${QUALQUER}segredo-curto";
		assertThatThrownBy(() -> ligar(Map.of("assistente.evolution-url", valor))).satisfies(e -> assertThat(mensagens(e))
				.doesNotContain("segredo-curto").doesNotContain("host-sintetico"));
	}

	@Test
	void ca25_4_placeholder_em_bot_e_healthchecks_nao_e_recusado_como_antes() {
		var p = ligar(Map.of("assistente.bot-url-interna-url", "${BOT_URL_INTERNA}", "assistente.hc-numeros-url", "${HC}"));
		assertThat(p.urlDoBot()).isEqualTo("${BOT_URL_INTERNA}");
		assertThat(p.urlDoHealthchecks()).isEqualTo("${HC}");
	}

	@Test
	void ca25_4_o_construtor_recusa_url_e_chave_com_placeholder() {
		assertThatThrownBy(() -> new NumerosProperties("${X}", "k", "", "", new NumerosProperties.Numeros(true)))
				.isInstanceOf(IllegalStateException.class).hasMessageContaining("assistente.evolution-url")
				.hasMessageNotContaining("${X}");
		assertThatThrownBy(() -> new NumerosProperties("http://127.0.0.1:1", "${K}", "", "", new NumerosProperties.Numeros(true)))
				.isInstanceOf(IllegalStateException.class).hasMessageContaining("assistente.evolution-key")
				.hasMessageNotContaining("${K}");
	}
}
