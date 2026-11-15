package br.com.confirmia.assistente.sessao;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.MvcResult;

import tools.jackson.databind.JsonNode;

/** CA04.10: GET /api/auditoria; portado de test_spec13_usuarios.py (filtros e paginação). */
class AuditoriaLeitorTest extends BaseDeSessao {

	private long linha(Long usuarioId, String login, String criadoEm, String alvo, int status) {
		jdbc.sql("INSERT INTO painel_auditoria (usuario_id, login, metodo, rota, alvo, status, criado_em) "
				+ "VALUES (?, ?, 'POST', '/api/numeros', ?, ?, ?)")
			.params(usuarioId, login, alvo, status, criadoEm)
			.update();
		return jdbc.sql("SELECT max(id) FROM painel_auditoria").query(Long.class).single();
	}

	private MvcResult ler(String consulta) {
		return obter("/api/auditoria" + consulta, tokenDoDono());
	}

	private List<String> dias(MvcResult r) {
		var l = new ArrayList<String>();
		corpo(r).get("itens").forEach(i -> l.add(i.get("criado_em").asString().substring(0, 10)));
		return l;
	}

	/** gestor (id 7): 01 e 03; master: 02, 04 e 05. */
	private void semear() {
		linha(7L, "gestor", "2026-10-01T10:00:00", null, 201);
		linha(null, "master", "2026-10-02T10:00:00", null, 201);
		linha(7L, "gestor", "2026-10-03T23:59:59", null, 201);
		linha(null, "master", "2026-10-04T00:00:00", null, 201);
		linha(null, "master", "2026-10-05T10:00:00", null, 201);
	}

	@Test
	void ca04_10_vazia() {
		// port: test_auditoria_vazia
		var r = ler("");
		assertThat(status(r)).isEqualTo(200);
		assertThat(corpo(r)).isEqualTo(JSON.readTree("{\"itens\":[],\"proximo\":null}"));
	}

	@Test
	void ca04_10_formato_do_item_alvo_como_objeto_e_mais_novas_primeiro() {
		long a = linha(null, "master", "2026-10-01T10:00:00", "{\"id\": 5}", 204);
		long b = linha(3L, "ana.x", "2026-10-02T10:00:00", null, 403);
		var r = ler("");
		var itens = corpo(r).get("itens");
		assertThat(itens.size()).isEqualTo(2);
		assertThat(itens.get(0)).isEqualTo(JSON.readTree("{\"id\":" + b
				+ ",\"usuario_id\":3,\"login\":\"ana.x\",\"metodo\":\"POST\",\"rota\":\"/api/numeros\",\"alvo\":null,"
				+ "\"status\":403,\"criado_em\":\"2026-10-02T10:00:00\"}"));
		assertThat(itens.get(1)).isEqualTo(JSON.readTree("{\"id\":" + a
				+ ",\"usuario_id\":null,\"login\":\"master\",\"metodo\":\"POST\",\"rota\":\"/api/numeros\",\"alvo\":{\"id\":5},"
				+ "\"status\":204,\"criado_em\":\"2026-10-01T10:00:00\"}"));
		assertThat(corpo(r).get("proximo").isNull()).isTrue();
	}

	@Test
	void ca04_10_filtros_de_usuario_e_de_data() {
		// port: test_auditoria_filtros_e_paginacao
		semear();
		assertThat(dias(ler(""))).containsExactly("2026-10-05", "2026-10-04", "2026-10-03", "2026-10-02", "2026-10-01");
		var gestor = corpo(ler("?usuario=7")).get("itens");
		assertThat(gestor.size()).isEqualTo(2);
		gestor.forEach(i -> assertThat(i.get("login").asString()).isEqualTo("gestor"));
		var master = corpo(ler("?usuario=master")).get("itens");
		assertThat(master.size()).isEqualTo(3);
		master.forEach(i -> assertThat(i.get("usuario_id").isNull()).isTrue());
		assertThat(dias(ler("?desde=2026-10-02&ate=2026-10-03"))).containsExactly("2026-10-03", "2026-10-02");
		assertThat(dias(ler("?desde=2026-10-04"))).containsExactly("2026-10-05", "2026-10-04");
		assertThat(dias(ler("?ate=2026-10-01"))).containsExactly("2026-10-01");
		assertThat(status(ler("?ate=9999-12-31"))).isEqualTo(200);
		assertThat(corpo(ler("?ate=9999-12-31")).get("itens").size()).isEqualTo(5);
		assertThat(dias(ler("?usuario=master&desde=2026-10-03"))).containsExactly("2026-10-05", "2026-10-04");
		assertThat(corpo(ler("?usuario=999")).get("itens").size()).isZero();
	}

	@Test
	void ca04_10_desde_e_ate_em_branco_sao_ignorados() {
		semear();
		assertThat(corpo(ler("?desde=&ate=")).get("itens").size()).isEqualTo(5);
		// espaços no template: o MockMvc os codifica como %20 e o servidor recebe "  " (com "%20%20" ele codificaria o %)
		assertThat(corpo(ler("?desde=  ")).get("itens").size()).isEqualTo(5);
	}

	@Test
	void ca04_10_desde_aceita_o_formato_basico_iso_como_o_date_fromisoformat_do_python_313() {
		// ambíguo na spec: o Python 3.13 aceita AAAAMMDD; se a decisão for recusar, mudar este teste
		semear();
		assertThat(dias(ler("?desde=20261004"))).containsExactly("2026-10-05", "2026-10-04");
	}

	@Test
	void ca04_10_paginacao_com_proximo_e_antes_de() {
		semear();
		var p1 = corpo(ler("?limite=2"));
		assertThat(p1.get("itens").size()).isEqualTo(2);
		assertThat(p1.get("proximo").isNull()).isFalse();
		assertThat(p1.get("proximo").asLong()).isEqualTo(p1.get("itens").get(1).get("id").asLong());
		var p2 = corpo(ler("?limite=2&antes_de=" + p1.get("proximo").asLong()));
		var p3 = corpo(ler("?limite=2&antes_de=" + p2.get("proximo").asLong()));
		var ids = new ArrayList<Long>();
		for (JsonNode p : new JsonNode[] { p1, p2, p3 }) {
			p.get("itens").forEach(i -> ids.add(i.get("id").asLong()));
		}
		assertThat(ids).hasSize(5).doesNotHaveDuplicates().isSortedAccordingTo(java.util.Comparator.reverseOrder());
		assertThat(p3.get("proximo").isNull()).isTrue();
	}

	@Test
	void ca04_10_proximo_vem_quando_a_pagina_enche_mesmo_sem_mais_linhas() {
		semear();
		var r = corpo(ler("?limite=5"));
		assertThat(r.get("itens").size()).isEqualTo(5);
		assertThat(r.get("proximo").asLong()).isEqualTo(r.get("itens").get(4).get("id").asLong());
		assertThat(corpo(ler("?limite=200")).get("proximo").isNull()).isTrue();
	}

	@ParameterizedTest
	@ValueSource(strings = { "?desde=ontem", "?ate=2026-13-01", "?usuario=abc", "?usuario=0", "?limite=0", "?limite=201",
			"?antes_de=0", "?usuario=1%20OR%201=1", "?desde=2026-10-01T00:00", "?limite=abc", "?antes_de=abc",
			"?desde=2026-10-011", "?usuario=-1", "?usuario=1234567890123456789", "?antes_de=9223372036854775808" })
	void ca04_10_parametro_invalido_da_422(String consulta) {
		// port: test_auditoria_filtros_e_paginacao (lista de inválidos)
		assertThat(status(ler(consulta))).as(consulta).isEqualTo(422);
	}

	@Test
	void ca04_10_so_o_dono_e_o_403_vem_antes_da_validacao() {
		long id = criarUsuario("gestor", Map.of("logs", "ver", "numeros", "editar"));
		var r = obter("/api/auditoria", tokenDoUsuarioComIat(id, 1));
		assertThat(status(r)).isEqualTo(403);
		assertThat(corpo(r).toString()).isEqualTo("{\"detail\":\"master\"}");
		assertThat(status(obter("/api/auditoria?limite=0", tokenDoUsuarioComIat(id, 1)))).isEqualTo(403);
		assertThat(status(obter("/api/auditoria", null))).isEqualTo(401);
	}

	@Test
	void ca04_10_ler_a_auditoria_nao_grava_linha() {
		semear();
		assertThat(status(ler(""))).isEqualTo(200);
		assertThat(contar("SELECT count(*) FROM painel_auditoria")).isEqualTo(5);
	}

	@Test
	void ca04_10_alvo_com_json_de_varios_ids_sai_como_objeto() {
		linha(null, "master", "2026-10-01T10:00:00", "{\"numero_id\": 3, \"id\": 9}", 200);
		assertThat(corpo(ler("")).get("itens").get(0).get("alvo")).isEqualTo(JSON.readTree("{\"numero_id\":3,\"id\":9}"));
	}
}
