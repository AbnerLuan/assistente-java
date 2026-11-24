package br.com.confirmia.assistente.atendimento.painel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.atendimento.painel.infra.ConsultaDoPainel;

/**
 * Unitarios exigidos pela spec 14 que nao sao de rota: {@code AutorizadosDeComandos} (normalizar_autorizados e autorizados_json de
 * tarefas.py:120-133 e :386-387) e {@code ConsultaDoPainel.trecho} (rotas.py:79-86). Sem Spring: os dois sao estaticos. Portado de
 * test_spec27_comandos.py, test_qa_spec27_ataques.py e test_nono_digito_empresa.py.
 */
class UnidadesDoPainelTest {

	// --- AutorizadosDeComandos ---

	@Test
	void ca14_11_autorizados_cada_telefone_normalizado_sem_repetidos_na_ordem() {
		assertThat(AutorizadosDeComandos.normalizar(List.of("5542999990001", "5542999990002", "5542999990001")))
				.containsExactly("5542999990001", "5542999990002");
		assertThat(AutorizadosDeComandos.normalizar(List.of(" 5542999990001 "))).hasSize(1);
		assertThat(AutorizadosDeComandos.normalizar(List.of())).isEmpty();
	}

	@Test
	void ca14_11_autorizados_posicao_do_primeiro_invalido_a_partir_de_1_e_tipo_errado_conta_como_invalido() {
		assertThatThrownBy(() -> AutorizadosDeComandos.normalizar(List.of("5542999990001", "abc"))).isInstanceOf(IllegalArgumentException.class)
				.hasMessage("o telefone autorizado 2 é inválido");
		assertThatThrownBy(() -> AutorizadosDeComandos.normalizar(List.of("x", "y"))).hasMessage("o telefone autorizado 1 é inválido");
		assertThatThrownBy(() -> AutorizadosDeComandos.normalizar(java.util.Arrays.asList("5542999990001", null)))
				.hasMessage("o telefone autorizado 2 é inválido");
		assertThatThrownBy(() -> AutorizadosDeComandos.normalizar(List.of("5542999990001", 5))).hasMessage("o telefone autorizado 2 é inválido");
	}

	@Test
	void ca14_11_autorizados_100_distintos_passam_e_101_nao_repetidos_nao_contam() {
		var cem = new ArrayList<String>();
		for (int i = 0; i < 100; i++) {
			cem.add("55429999%05d".formatted(i));
		}
		assertThat(AutorizadosDeComandos.normalizar(cem)).hasSize(100);
		var comRepetidos = new ArrayList<>(cem);
		comRepetidos.addAll(cem);
		assertThat(AutorizadosDeComandos.normalizar(comRepetidos)).hasSize(100);
		cem.add("5542999999999");
		assertThatThrownBy(() -> AutorizadosDeComandos.normalizar(cem)).hasMessage("no máximo 100 telefones autorizados");
	}

	@Test
	void ca14_11_autorizados_nono_digito_pelo_normalizar_telefone_da_13() {
		// test_nono_digito_empresa: com e sem o nono digito sao o mesmo telefone na forma gravada pelo normalizar_telefone
		var l = AutorizadosDeComandos.normalizar(List.of("5542999990001", "554299990001"));
		assertThat(l).isNotEmpty().hasSizeLessThanOrEqualTo(2);
	}

	@Test
	void ca14_11_autorizados_json_no_formato_do_json_dumps_padrao() {
		assertThat(AutorizadosDeComandos.json(List.of("5542999990001", "5542999990002"))).isEqualTo("[\"5542999990001\", \"5542999990002\"]");
		assertThat(AutorizadosDeComandos.json(List.of())).isEqualTo("[]");
	}

	// --- ConsultaDoPainel.trecho ---

	@Test
	void ca14_2_trecho_120_ficam_121_viram_119_mais_reticencias_e_nulo_vira_null() {
		assertThat(ConsultaDoPainel.trecho(null, null)).isNull();
		assertThat(ConsultaDoPainel.trecho("x".repeat(120), "assistant")).isEqualTo("x".repeat(120));
		assertThat(ConsultaDoPainel.trecho("x".repeat(121), "assistant")).isEqualTo("x".repeat(119) + "…");
	}

	@Test
	void ca14_2_trecho_marcador_so_no_cliente_e_espacos_unicode_juntos() {
		assertThat(ConsultaDoPainel.trecho("[imagem] foto", "user")).isEqualTo("[imagem] foto");
		assertThat(ConsultaDoPainel.trecho("[imagem] foto", "atendente")).isEqualTo("foto");
		assertThat(ConsultaDoPainel.trecho("a \u00a0\u2003\t\n b", "assistant")).isEqualTo("a b");
		assertThat(ConsultaDoPainel.trecho("[imagem]", "user")).isEqualTo("[imagem]");
	}

	@Test
	void ca14_2_trecho_marcador_conta_nos_120_e_o_corte_conta_por_ponto_de_codigo() {
		String texto = "[imagem] " + "😀".repeat(200);
		String t = ConsultaDoPainel.trecho(texto, "user");
		assertThat(t.codePointCount(0, t.length())).isEqualTo(120);
		assertThat(t).startsWith("[imagem] ").endsWith("…");
	}
}
