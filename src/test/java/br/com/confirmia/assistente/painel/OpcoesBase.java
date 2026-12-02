package br.com.confirmia.assistente.painel;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import br.com.confirmia.assistente.painel.AnthropicFalsa.Modelo;
import tools.jackson.databind.JsonNode;

/**
 * CA05.3 (D2, D8): {@code GET /api/opcoes}. Ferramentas e tipos de destino por perfil, na ordem do Python; modelos pela
 * Anthropic falsa no formato {@code {id, nome}}, com cache de 1 h pelo Clock e a lista de reserva em falha, timeout ou
 * lista vazia (sem cache). Portado de test_painel_api.py (test_opcoes_*). Roda nos dois perfis: o perfil só muda
 * {@code ferramentas} e {@code tipos_destino}.
 */
@ExtendWith(OutputCaptureExtension.class)
abstract class OpcoesBase extends BaseDePainel {

	/** MODELOS_RESERVA de agentes.py:340-346, na ordem. */
	static final List<Map<String, String>> RESERVA = List.of(
			Map.of("id", "claude-sonnet-5", "nome", "Claude Sonnet 5"),
			Map.of("id", "claude-opus-5-5", "nome", "Claude Opus 5.5"),
			Map.of("id", "claude-opus-5", "nome", "Claude Opus 5"),
			Map.of("id", "claude-haiku-4-5", "nome", "Claude Haiku 4.5"),
			Map.of("id", "claude-fable-5-1", "nome", "Claude Fable 5.1"));

	protected JsonNode opcoes() {
		var r = obter("/api/opcoes", tokenDoDono());
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		return corpo(r);
	}

	/** CAF.2: no ATENDIMENTO a reserva sai sem os modelos que recusam ferramenta forçada (Opus 5.5 e Fable 5.1). */
	protected void confereReservaDoPerfil(JsonNode modelos) {
		if (!tiposEsperados().equals(List.of("MODULO"))) {
			confereReserva(modelos);
			return;
		}
		assertThat(ids(modelos)).containsExactly("claude-sonnet-5", "claude-opus-5", "claude-haiku-4-5");
	}

	protected static void confereReserva(JsonNode modelos) {
		assertThat(modelos.size()).isEqualTo(RESERVA.size());
		for (int i = 0; i < RESERVA.size(); i++) {
			assertThat(chaves(modelos.get(i))).containsExactly("id", "nome");
			assertThat(modelos.get(i).get("id").asString()).isEqualTo(RESERVA.get(i).get("id"));
			assertThat(modelos.get(i).get("nome").asString()).isEqualTo(RESERVA.get(i).get("nome"));
		}
	}

	protected static List<String> ids(JsonNode modelos) {
		var lista = new java.util.ArrayList<String>();
		modelos.forEach(m -> lista.add(m.get("id").asString()));
		return lista;
	}

	// --- por perfil (D8) ---

	protected abstract List<String> ferramentasEsperadas();

	protected abstract List<String> tiposEsperados();

	@Test
	void ca05_3_ferramentas_e_tipos_de_destino_do_perfil_na_ordem_do_python() {
		var o = opcoes();
		assertThat(chaves(o)).containsExactlyInAnyOrder("modelos", "ferramentas", "tipos_destino");
		assertThat(textos(o.get("ferramentas"))).isEqualTo(ferramentasEsperadas());
		assertThat(textos(o.get("tipos_destino"))).isEqualTo(tiposEsperados());
	}

	// --- autenticação ---

	@Test
	void ca05_3_sem_token_da_401_e_qualquer_sessao_alcanca() {
		espera(obter("/api/opcoes", null), 401, AUSENTE);
		espera(obter("/api/opcoes", "lixo"), 401, INVALIDO);
		assertThat(status(obter("/api/opcoes", usuario("sem-nada")))).isEqualTo(200);
		assertThat(status(obter("/api/opcoes", usuario("so-logs", Map.of("logs", "ver"))))).isEqualTo(200);
		assertThat(status(semCorpo("POST", "/api/opcoes", tokenDoDono()))).isEqualTo(405);
	}

	@Test
	void ca05_3_a_leitura_nao_grava_auditoria() {
		opcoes();
		assertThat(auditoriaTodas()).isEmpty();
	}

	// --- modelos ---

	@Test
	void ca05_3_modelos_vem_da_anthropic_falsa_no_formato_id_nome() {
		anthropic.modelos(new Modelo("claude-novo", "Claude Novo"), new Modelo("m2", null), new Modelo("m3", ""),
				new Modelo("claude-uni-🎉", "Cláude 🎉 ção"));
		var modelos = opcoes().get("modelos");
		assertThat(modelos.size()).isEqualTo(4);
		for (JsonNode m : modelos) {
			assertThat(chaves(m)).containsExactly("id", "nome");
		}
		assertThat(modelos.get(0).get("nome").asString()).isEqualTo("Claude Novo");
		assertThat(modelos.get(1).get("nome").asString()).as("display_name nulo: o nome é o id").isEqualTo("m2");
		assertThat(modelos.get(2).get("nome").asString()).as("display_name vazio: o nome é o id").isEqualTo("m3");
		assertThat(modelos.get(3).get("id").asString()).isEqualTo("claude-uni-🎉");
		assertThat(modelos.get(3).get("nome").asString()).isEqualTo("Cláude 🎉 ção");
		assertThat(ids(modelos)).containsExactly("claude-novo", "m2", "m3", "claude-uni-🎉");
	}

	/** CAF2.1 pela lista da API: no ATENDIMENTO sai o modelo sem ferramenta forçada; no PESSOAL os dois ficam. */
	@Test
	void caf2_1_modelos_da_api_no_atendimento_sem_os_recusados_e_no_pessoal_inteiros() {
		anthropic.modelos(new Modelo("claude-opus-5-5-20260101", "Opus 5.5"), new Modelo("claude-opus-5", "Opus 5"));
		var esperado = tiposEsperados().equals(List.of("MODULO")) ? List.of("claude-opus-5")
				: List.of("claude-opus-5-5-20260101", "claude-opus-5");
		assertThat(ids(opcoes().get("modelos"))).isEqualTo(esperado);
	}

	@Test
	void ca05_3_o_pedido_e_um_get_v1_models_com_a_chave_no_cabecalho_e_nunca_na_url() {
		anthropic.modelos(new Modelo("m1", "Um"));
		opcoes();
		var pedido = anthropic.pedidos().getFirst();
		assertThat(pedido.metodo()).isEqualTo("GET");
		assertThat(pedido.caminho()).isEqualTo("/v1/models");
		assertThat(pedido.header("x-api-key")).isEqualTo(AnthropicFalsa.CHAVE);
		assertThat(pedido.header("anthropic-version")).isEqualTo("2023-06-01");
		assertThat(String.valueOf(pedido.consulta())).doesNotContain(AnthropicFalsa.CHAVE);
	}

	@Test
	void ca05_3_a_segunda_chamada_dentro_de_1_h_usa_o_cache_mesmo_com_a_anthropic_fora() {
		anthropic.modelos(new Modelo("m1", "Um"), new Modelo("m2", null));
		var primeira = opcoes().get("modelos");
		assertThat(ids(primeira)).containsExactly("m1", "m2");
		anthropic.modelos(new Modelo("outro", "Outro"));
		anthropic.falhar("500");
		for (int i = 0; i < 3; i++) {
			assertThat(ids(opcoes().get("modelos"))).containsExactly("m1", "m2");
		}
		assertThat(anthropic.pedidos()).as("1 pedido só").hasSize(1);
		// port: test_opcoes_cacheia_sucesso
	}

	@Test
	void ca05_3_o_cache_dura_1_h_medida_pelo_clock_nem_um_segundo_a_menos() {
		anthropic.modelos(new Modelo("m1", "Um"));
		opcoes();
		anthropic.modelos(new Modelo("m2", "Dois"));
		relogio.avancar(Duration.ofSeconds(3599));
		assertThat(ids(opcoes().get("modelos"))).as("aos 3599 s ainda é o cache").containsExactly("m1");
		assertThat(anthropic.pedidos()).hasSize(1);
		relogio.avancar(Duration.ofSeconds(1));
		assertThat(ids(opcoes().get("modelos"))).as("aos 3600 s busca de novo").containsExactly("m2");
		assertThat(anthropic.pedidos()).hasSize(2);
		// o novo cache começa agora
		relogio.avancar(Duration.ofSeconds(3599));
		opcoes();
		assertThat(anthropic.pedidos()).hasSize(2);
		// port: test_opcoes_cache_expira
	}

	@Test
	void ca05_3_depois_de_1_h_pelo_clock_busca_de_novo_e_o_tempo_de_parede_nao_conta() {
		anthropic.modelos(new Modelo("m1", "Um"));
		opcoes();
		relogio.avancar(Duration.ofHours(1).plusSeconds(1));
		anthropic.modelos(new Modelo("m2", "Dois"));
		assertThat(ids(opcoes().get("modelos"))).containsExactly("m2");
		assertThat(anthropic.pedidos()).hasSize(2);
	}

	@ParameterizedTest
	@ValueSource(strings = {"500", "403", "nao_json", "vazio", "invalida", "derrubar"})
	void ca05_3_falha_da_anthropic_devolve_a_reserva_e_nao_fica_em_cache(String modo) {
		anthropic.falhar(modo);
		confereReservaDoPerfil(opcoes().get("modelos"));
		confereReservaDoPerfil(opcoes().get("modelos"));
		// D10 (b) da spec 18b: como o max_retries=2 do SDK do Python, 500 e erro de conexão (derrubar) têm 3 pedidos por busca
		// (1 + 2 retentativas); 403, corpo que não é JSON, vazio e inválido não são repetidos: 1 pedido por busca
		int porBusca = modo.equals("500") || modo.equals("derrubar") ? 3 : 1;
		assertThat(anthropic.pedidos()).as("a falha não entra no cache: tenta de novo").hasSize(2 * porBusca);
		anthropic.falhar(null);
		anthropic.modelos(new Modelo("claude-novo", "Claude Novo"));
		assertThat(ids(opcoes().get("modelos"))).containsExactly("claude-novo");
		// port: test_opcoes_falha_qualquer_usa_reserva_e_nao_cacheia
	}

	@Test
	void ca05_3_lista_vazia_devolve_a_reserva_e_nao_fica_em_cache() {
		anthropic.modelos();
		confereReservaDoPerfil(opcoes().get("modelos"));
		anthropic.modelos(new Modelo("m1", "Um"));
		assertThat(ids(opcoes().get("modelos"))).containsExactly("m1");
		// port: test_opcoes_lista_vazia_usa_reserva
	}

	@Test
	void ca05_3_timeout_de_10_s_devolve_a_reserva_e_nao_fica_em_cache() {
		anthropic.modelos(new Modelo("claude-lento", "Lento"));
		anthropic.atrasar(15_000);
		long inicio = System.nanoTime();
		var o = opcoes();
		long ms = (System.nanoTime() - inicio) / 1_000_000;
		confereReservaDoPerfil(o.get("modelos"));
		assertThat(ms).as("timeout de 10 s").isBetween(9_500L, 14_000L);
		// a Anthropic volta: a lista nova aparece (a reserva não ficou em cache)
		anthropic.atrasar(0);
		assertThat(ids(opcoes().get("modelos"))).containsExactly("claude-lento");
		// port: test_opcoes_timeout_usa_reserva
	}

	@Test
	void ca05_3_paginacao_segue_has_more_com_after_id_e_junta_as_paginas_na_ordem() {
		anthropic.modelos(new Modelo("m1", "Um"), new Modelo("m2", "Dois"), new Modelo("m3", "Tres"),
				new Modelo("m4", "Quatro"), new Modelo("m5", null));
		anthropic.porPagina(2);
		var modelos = opcoes().get("modelos");
		assertThat(ids(modelos)).containsExactly("m1", "m2", "m3", "m4", "m5");
		assertThat(modelos.get(4).get("nome").asString()).isEqualTo("m5");
		var pedidos = anthropic.pedidos();
		assertThat(pedidos).hasSize(3);
		assertThat(pedidos.get(0).parametro("after_id")).isNull();
		assertThat(pedidos.get(1).parametro("after_id")).isEqualTo("m2");
		assertThat(pedidos.get(2).parametro("after_id")).isEqualTo("m4");
		pedidos.forEach(p -> assertThat(p.header("x-api-key")).isEqualTo(AnthropicFalsa.CHAVE));
	}

	@Test
	void ca05_3_falha_no_meio_da_paginacao_que_a_retentativa_cura_traz_a_lista_toda() {
		// D10 (b) da spec 18b: o 2º pedido (página 2) leva 500, a retentativa (3º pedido) dá certo: a lista vem em vez da reserva,
		// como no SDK do Python (max_retries=2 em cada página)
		anthropic.modelos(new Modelo("m1", "Um"), new Modelo("m2", "Dois"), new Modelo("m3", "Tres"));
		anthropic.porPagina(2);
		anthropic.falharNaPagina(2);
		assertThat(ids(opcoes().get("modelos"))).containsExactly("m1", "m2", "m3");
		assertThat(anthropic.pedidos()).hasSize(3);
		assertThat(anthropic.pedidos().get(2).parametro("after_id")).as("a retentativa repete a página 2").isEqualTo("m2");
		// port: test_opcoes_falha_no_meio_da_paginacao_usa_reserva (agora só quando as 3 tentativas da página falham)
	}

	@Test
	void ca05_3_falha_no_meio_da_paginacao_que_esgota_as_retentativas_devolve_a_reserva_e_nao_fica_em_cache() {
		anthropic.modelos(new Modelo("m1", "Um"), new Modelo("m2", "Dois"), new Modelo("m3", "Tres"));
		anthropic.porPagina(2);
		anthropic.roteiro(AnthropicFalsa.Passo.ok(), AnthropicFalsa.Passo.status(500), AnthropicFalsa.Passo.status(500),
				AnthropicFalsa.Passo.status(500));
		confereReservaDoPerfil(opcoes().get("modelos"));
		assertThat(anthropic.pedidos()).as("página 1 e as 3 tentativas da página 2").hasSize(4);
		anthropic.roteiro();
		assertThat(ids(opcoes().get("modelos"))).containsExactly("m1", "m2", "m3");
	}

	@Test
	void ca05_3_a_reserva_nao_e_alterada_por_quem_chamou() {
		anthropic.falhar("500");
		var primeira = opcoes();
		var segunda = opcoes();
		assertThat(primeira.get("modelos")).isEqualTo(segunda.get("modelos"));
		confereReservaDoPerfil(segunda.get("modelos"));
	}

	// --- a chave nunca vaza (garantia 5) ---

	@Test
	void ca05_3_a_chave_nao_aparece_na_resposta_nem_no_log_nem_no_banco_nem_quando_a_anthropic_a_ecoa(CapturedOutput saida) {
		anthropic.falhar("500"); // o corpo do erro ecoa a chave
		var r = obter("/api/opcoes", tokenDoDono());
		assertThat(texto(r)).doesNotContain(AnthropicFalsa.CHAVE);
		anthropic.falhar("403");
		assertThat(texto(obter("/api/opcoes", tokenDoDono()))).doesNotContain(AnthropicFalsa.CHAVE);
		anthropic.falhar(null);
		anthropic.modelos(new Modelo("m1", "Um"));
		var ok = obter("/api/opcoes", tokenDoDono());
		assertThat(status(ok)).isEqualTo(200);
		assertThat(ids(corpo(ok).get("modelos"))).containsExactly("m1");
		assertThat(texto(ok)).doesNotContain(AnthropicFalsa.CHAVE);
		assertThat(saida.getAll()).doesNotContain(AnthropicFalsa.CHAVE);
		assertThat(despejoDoBanco()).doesNotContain(AnthropicFalsa.CHAVE);
		assertThat(auditoriaTodas()).isEmpty();
	}

	@Test
	void ca05_3_falha_loga_so_o_tipo_da_excecao_sem_o_corpo_da_resposta(CapturedOutput saida) {
		anthropic.falhar("500");
		opcoes();
		assertThat(saida.getAll()).doesNotContain("falha com a chave");
	}
}
