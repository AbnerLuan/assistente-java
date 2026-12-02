package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.canal.LogDeTeste;

/** CAF4.1 e CAF4.2: o pedido do atendimento nunca leva um modelo que recusa ferramenta forçada, e o formato do pedido não muda. */
class ModeloSemForcadoNoPedidoTest {

	private static ConfigDoAtendimento.Config config(String modelo) {
		return new ConfigDoAtendimento.Config(1L, "real", null, null, 8, 120, 30, "{}", "America/Sao_Paulo", 20, 10, null, 20,
				"Vou verificar.", null, null, null, modelo, null, null, null, null, null);
	}

	private static final Map<String, Object> PEDIDO = Map.of("mensagem", "oi");

	@Test
	void caf4_1_modelo_gravado_sem_forcado_cai_no_padrao_e_avisa_sem_segredo() {
		try (var log = new LogDeTeste()) {
			var p = IaNaNuvem.parametros(PEDIDO, config("claude-opus-5-5-20260101"));
			assertThat(p.get("model")).isEqualTo("claude-sonnet-5");
			assertThat(p).containsKeys("tool_choice", "thinking");
			assertThat(log.tem("WARNING", "claude-opus-5-5-20260101")).isTrue();
			assertThat(log.tem("WARNING", "claude-sonnet-5")).isTrue();
			assertThat(log.tudo()).doesNotContain("x-api-key");
		}
	}

	@Test
	void caf4_1_o_aviso_sai_uma_vez_por_id_de_modelo() {
		try (var log = new LogDeTeste()) {
			IaNaNuvem.parametros(PEDIDO, config("claude-mythos-5-1-20990101"));
			IaNaNuvem.parametros(PEDIDO, config("claude-mythos-5-1-20990101"));
			assertThat(log.quantos("WARNING", "claude-mythos-5-1-20990101")).isEqualTo(1);
		}
	}

	@Test
	void caf4_1_todos_os_recusados_caem_no_padrao() {
		for (String id : new String[]{"claude-sonnet-5-5", "claude-opus-5-5", "claude-fable-5-1", "claude-fable-5-2", "claude-mythos-5-1",
				"claude-mythos-5-2"}) {
			assertThat(IaNaNuvem.parametros(PEDIDO, config(id)).get("model")).as(id).isEqualTo("claude-sonnet-5");
		}
	}

	@Test
	void caf4_2_modelo_aceito_ou_vazio_segue_como_antes_e_sem_aviso() {
		try (var log = new LogDeTeste()) {
			assertThat(IaNaNuvem.parametros(PEDIDO, config("claude-haiku-4-5")).get("model")).isEqualTo("claude-haiku-4-5");
			assertThat(IaNaNuvem.parametros(PEDIDO, config("claude-opus-5")).get("model")).isEqualTo("claude-opus-5");
			assertThat(IaNaNuvem.parametros(PEDIDO, config("")).get("model")).isEqualTo("claude-sonnet-5");
			assertThat(IaNaNuvem.parametros(PEDIDO, config(null)).get("model")).isEqualTo("claude-sonnet-5");
			assertThat(log.linhas()).noneMatch(l -> l.startsWith("WARNING"));
		}
	}
}
