package br.com.confirmia.assistente.atendimento.envios;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.nucleo.CatalogoDePermissoes;
import tools.jackson.databind.JsonNode;

/**
 * CA16.2 (catalogo, permissoes e auditoria no ATENDIMENTO), CA16.6 (leitura) e CA16.21 (herdados da 14: 413, 400, string_unicode, Id fora
 * da faixa) nas 7 rotas de /api/atendimento/envios. Portados de test_spec26_envio_massa.py (CA26.1, e "isolamento e leitura").
 */
class PermissoesELeituraTest extends BaseDoEnvioEmMassa {

	private static final List<String> ROTAS_POST = List.of("/previa", "", "/1/pausar", "/1/retomar", "/1/cancelar");

	private String editor() {
		return tokenDe("editor", Map.of("atendimento_envio_massa", "editar"));
	}

	private String soVer() {
		return tokenDe("so_ver", Map.of("atendimento_envio_massa", "ver"));
	}

	// --- CA16.2 ---

	@Test
	void ca16_2_as_7_rotas_estao_no_catalogo_com_ver_nos_dois_get_e_editar_nos_cinco_post() { // port: test_ca26_1_rotas_no_catalogo_do_atendimento_com_niveis
		for (String rota : List.of("/api/atendimento/envios", "/api/atendimento/envios/{id}")) {
			assertThat(CatalogoDePermissoes.exigencia("GET", rota)).as(rota).containsExactly("atendimento_envio_massa", "ver");
		}
		for (String rota : List.of("/api/atendimento/envios/previa", "/api/atendimento/envios", "/api/atendimento/envios/{id}/pausar",
				"/api/atendimento/envios/{id}/retomar", "/api/atendimento/envios/{id}/cancelar")) {
			assertThat(CatalogoDePermissoes.exigencia("POST", rota)).as(rota).containsExactly("atendimento_envio_massa", "editar");
		}
		assertThat(CatalogoDePermissoes.FUNCOES.get("atendimento_envio_massa").niveis()).contains("ver", "editar");
	}

	@Test
	void ca16_2_toda_rota_de_envios_do_aplicativo_tem_par_no_catalogo() { // port: test_ca26_1_toda_rota_de_envios_do_app_esta_no_catalogo
		var mapeamentos = new java.util.ArrayList<String>();
		for (var entrada : contexto.getBean(org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping.class)
			.getHandlerMethods().entrySet()) {
			var info = entrada.getKey();
			for (String padrao : info.getPathPatternsCondition().getPatternValues()) {
				if (padrao.startsWith("/api/atendimento/envios")) {
					for (var metodo : info.getMethodsCondition().getMethods()) {
						mapeamentos.add(metodo + " " + padrao);
						assertThat(CatalogoDePermissoes.exigencia(metodo.name(), padrao)).as(metodo + " " + padrao).isNotNull();
					}
				}
			}
		}
		assertThat(mapeamentos).hasSize(7);
	}

	@org.springframework.beans.factory.annotation.Autowired
	org.springframework.context.ApplicationContext contexto;

	@Test
	void ca16_2_sem_token_e_token_expirado_401_e_nenhum_lote_e_criado() { // port: test_ca26_1_sem_token_401_e_token_expirado_401
		long u = criarUsuario("expirado", Map.of("atendimento_envio_massa", "editar"));
		String expirado = tokenExpirado(u);
		for (String token : new String[] { null, expirado, "lixo" }) {
			assertThat(http("GET", API + URL, token, (String) null).status()).as(String.valueOf(token)).isEqualTo(401);
			assertThat(http("GET", API + URL + "/1", token, (String) null).status()).isEqualTo(401);
			assertThat(http("POST", API + URL, token, json(corpo())).status()).isEqualTo(401);
			assertThat(http("POST", API + URL + "/previa", token, "{}").status()).isEqualTo(401);
			for (String acao : List.of("pausar", "retomar", "cancelar")) {
				assertThat(http("POST", API + URL + "/1/" + acao, token, (String) null).status()).isEqualTo(401);
			}
		}
		assertThat(quantosLotes()).isZero();
	}

	private String tokenExpirado(long usuarioId) {
		return assinar(CABECALHO, payload("\"u:" + usuarioId + "\"", "1", expiraEm(java.time.Duration.ofSeconds(-5))), SEGREDO);
	}

	@Test
	void ca16_2_sem_a_funcao_403_nas_7_rotas_sem_efeito_e_eu_nao_traz_a_funcao() { // port: test_ca26_1_sem_a_funcao_403_...
		String outra = tokenDe("outra", Map.of("atendimento_envio", "editar", "atendimento_fila", "editar"));
		assertThat(http("GET", API + URL, outra, (String) null).status()).isEqualTo(403);
		assertThat(http("GET", API + URL + "/1", outra, (String) null).status()).isEqualTo(403);
		Resp r = http("POST", API + URL, outra, json(corpo()));
		assertThat(r.status()).isEqualTo(403);
		assertThat(r.detail()).isEqualTo("atendimento_envio_massa");
		for (String sufixo : List.of("/previa", "/1/pausar", "/1/retomar", "/1/cancelar")) {
			assertThat(http("POST", API + URL + sufixo, outra, "{}").status()).as(sufixo).isEqualTo(403);
		}
		assertThat(quantosLotes()).isZero();
		var eu = http("GET", "/api/eu", outra, (String) null).json();
		assertThat(eu.path("permissoes").has("atendimento_envio_massa")).isFalse();
		assertThat(evo.pedidos()).isEmpty();
	}

	@Test
	void ca16_2_ver_le_mas_nao_escreve_e_editar_faz_tudo() { // port: test_ca26_1_ver_le_mas_nao_escreve_e_editar_faz_tudo
		long id = novoLote();
		String ver = soVer();
		assertThat(http("GET", API + URL, ver, (String) null).status()).isEqualTo(200);
		assertThat(http("GET", API + URL + "/" + id, ver, (String) null).status()).isEqualTo(200);
		assertThat(http("POST", API + URL + "/previa", ver, json(Map.of("numero_id", numA, "numeros", List.of(tel(1))))).status()).isEqualTo(403);
		assertThat(criarComo(ver, "numero_id", numB).status()).isEqualTo(403);
		for (String acao : List.of("pausar", "retomar", "cancelar")) {
			assertThat(http("POST", API + URL + "/" + id + "/" + acao, ver, (String) null).status()).as(acao).isEqualTo(403);
		}
		assertThat(estadoDoLote(id)).isEqualTo("em_andamento");
		String editar = editor();
		assertThat(http("GET", API + URL, editar, (String) null).status()).isEqualTo(200);
		Resp r = http("POST", API + URL + "/" + id + "/pausar", editar, (String) null);
		assertThat(r.status()).isEqualTo(200);
		assertThat(r.json().path("estado").asString()).isEqualTo("pausado");
		var eu = http("GET", "/api/eu", editar, (String) null).json();
		assertThat(eu.path("permissoes").path("atendimento_envio_massa").asString()).isEqualTo("editar");
	}

	@Test
	void ca16_2_o_lote_grava_quem_criou_o_dono_master_e_o_usuario_com_id_e_aceite() { // port: test_ca26_1_lote_grava_quem_criou_...
		long id = novoLote();
		assertThat(lote(id).get("login")).isEqualTo("master");
		assertThat(lote(id).get("usuario_id")).isNull();
		assertThat(lote(id).get("aceite_em")).isEqualTo(agoraMais(0));
		Resp r = criarComo(editor(), "numero_id", numB);
		assertThat(r.status()).isEqualTo(201);
		var l2 = lote(r.json().path("id").asLong());
		assertThat(l2.get("login")).isEqualTo("editor");
		assertThat(l2.get("usuario_id")).isNotNull();
		assertThat(l2.get("aceite_em")).isNotNull();
		assertThat(r.corpo()).as("a resposta nunca traz o usuario_id").doesNotContain("usuario_id");
	}

	@Test
	void ca16_2_toda_escrita_grava_auditoria_com_o_status_real_e_so_o_id_no_alvo() { // D14 (CA26.13: auditoria sem corpo nem telefone)
		long id = novoLote();
		acao(id, "pausar");
		acao(id, "pausar"); // 409
		acao(987654, "cancelar"); // 404
		criar("texto", ""); // 422 (o lote ativo ja existe, mas o texto vem primeiro)
		var audit = auditoriaDoAtendimento();
		assertThat(audit).hasSize(5);
		assertThat(audit).extracting(a -> l(a.get("status"))).containsExactly(201L, 200L, 409L, 404L, 422L);
		assertThat(audit.get(0).get("alvo")).as("nada no POST /envios").satisfiesAnyOf(a -> assertThat(a).isNull(), a -> assertThat(a).isEqualTo("{}"));
		assertThat(s(audit.get(1).get("alvo"))).isEqualTo("{\"id\": " + id + "}");
		assertThat(s(audit.get(3).get("alvo"))).isEqualTo("{\"id\": 987654}");
		for (var a : audit) {
			assertThat(a.toString()).doesNotContain("MARCA26TEXTO").doesNotContain(tel(1)).doesNotContain(tel(2));
		}
	}

	// --- CA16.6 ---

	@Test
	void ca16_6_listar_vazio() { // port: test_ca26_listar_vazio
		Resp r = get(URL);
		assertThat(r.status()).isEqualTo(200);
		assertThat(r.corpo()).isEqualTo("[]");
	}

	@Test
	void ca16_6_listar_com_contagens_filtros_e_ordem() { // port: test_ca26_listar_com_contagens_filtros_e_ordem
		long a = novoLote("numeros", tels(1, 3));
		acao(a, "cancelar");
		long b = novoLote("numero_id", numB, "numeros", tels(1, 2));
		long c = novoLote("numeros", List.of(tel(1)));
		jdbc.sql("UPDATE atendimento_envio_item SET estado = 'enviado' WHERE lote_id = ? AND ordem = 0").param(b).update();
		var todos = get(URL).json();
		assertThat(todos.size()).isEqualTo(3);
		assertThat(todos.get(0).path("id").asLong()).isEqualTo(c);
		assertThat(todos.get(1).path("id").asLong()).isEqualTo(b);
		assertThat(todos.get(2).path("id").asLong()).isEqualTo(a);
		assertThat(todos.get(0).has("texto")).as("a lista nao traz o texto").isFalse();
		assertThat(todos.get(1).path("total").asInt()).isEqualTo(2);
		assertThat(chaves(todos.get(1).path("contagens"))).containsExactly("enviado", "pendente");
		assertThat(todos.get(1).path("numero_apelido").asString()).isEqualTo("Maria - Suporte");
		assertThat(todos.get(2).path("contagens").path("cancelado").asInt()).isEqualTo(3);
		assertThat(get(URL + "?numero_id=" + numB).json().size()).isEqualTo(1);
		assertThat(get(URL + "?estado=cancelado").json().get(0).path("id").asLong()).isEqualTo(a);
		assertThat(get(URL + "?estado=em_andamento&numero_id=" + numA).json().size()).isEqualTo(1);
		assertThat(get(URL + "?estado=concluido").json().size()).isZero();
		assertThat(get(URL + "?limite=2").json().size()).isEqualTo(2);
		assertThat(todos.toString()).doesNotContain("\"chave\"").doesNotContain("apikey").doesNotContain("senha_hash").doesNotContain("usuario_id");
	}

	@Test
	void ca16_6_detalhe_pagina_os_itens_e_mostra_texto_e_proxima_pagina() { // port: test_ca26_detalhe_pagina_os_itens_...
		long id = novoLote("numeros", tels(1, 7));
		Resp r = get(URL + "/" + id + "?limite=3");
		assertThat(r.status()).isEqualTo(200);
		JsonNode j = r.json();
		assertThat(j.path("texto").asString()).isEqualTo(TEXTO);
		assertThat(j.path("itens")).hasSize(3);
		assertThat(j.path("proxima_pagina").asInt()).isEqualTo(2);
		var vistos = new ArrayList<Integer>();
		j.path("itens").forEach(i -> vistos.add(i.path("ordem").asInt()));
		Integer depois = 2;
		while (depois != null) {
			JsonNode p = get(URL + "/" + id + "?limite=3&depois_de=" + depois).json();
			p.path("itens").forEach(i -> vistos.add(i.path("ordem").asInt()));
			depois = p.path("proxima_pagina").isNull() ? null : p.path("proxima_pagina").asInt();
		}
		assertThat(vistos).containsExactly(0, 1, 2, 3, 4, 5, 6);
		assertThat(get(URL + "/" + id + "?limite=7").json().path("proxima_pagina").asInt()).as("pagina cheia").isEqualTo(6);
		assertThat(get(URL + "/" + id + "?limite=8").json().path("proxima_pagina").isNull()).isTrue();
		assertThat(get(URL + "/" + id + "?depois_de=-1").json().path("itens")).hasSize(7);
		assertThat(get(URL + "/" + id).json().path("proximo_envio_em").asString()).isEqualTo(agoraMais(0));
	}

	@Test
	void ca16_6_parametros_invalidos_422_e_lote_inexistente_404() { // port: test_ca26_get_envios_previa_nao_e_confundido_com_um_lote, test_ca26_11_lote_inexistente_...
		for (String url : List.of(URL + "?estado=qualquer", URL + "?limite=0", URL + "?limite=201", URL + "?numero_id=abc",
				URL + "/1?limite=0", URL + "/1?limite=201", URL + "/1?depois_de=-2", URL + "/0", URL + "/9223372036854775808",
				URL + "/abc", URL + "?numero_id=0")) {
			assertThat(get(url).status()).as(url).isEqualTo(422);
		}
		assertThat(get(URL + "/previa").status()).as("GET /envios/previa e o {id}: 422, nao 405").isEqualTo(422);
		Resp r = get(URL + "/9223372036854775807");
		assertThat(r.status()).isEqualTo(404);
		assertThat(r.detail()).isEqualTo("lote_nao_encontrado");
		assertThat(get(URL + "?limite=200").status()).isEqualTo(200);
		assertThat(get(URL + "/1?limite=200&depois_de=-1").status()).isEqualTo(404);
	}

	@Test
	void ca16_6_a_resposta_nunca_traz_chave_apikey_senha_hash_nem_usuario_id() { // port: test_ca26_13_get_do_lote_nao_devolve_credencial_...
		long id = novoLote();
		for (String corpo : List.of(get(URL + "/" + id).corpo(), get(URL).corpo(), acao(id, "pausar").corpo())) {
			assertThat(corpo).doesNotContain("\"chave\"").doesNotContain("apikey").doesNotContain("senha_hash").doesNotContain("usuario_id")
				.doesNotContain(EvolutionFalsaChave());
		}
	}

	private static String EvolutionFalsaChave() {
		return br.com.confirmia.assistente.numeros.EvolutionFalsa.CHAVE;
	}

	// --- CA16.21 ---

	@Test
	void ca16_21_413_acima_de_1_mib_400_para_utf8_invalido_antes_do_token_nas_5_rotas_post() { // D16 da 14
		byte[] gigante = new byte[1024 * 1024 + 1];
		java.util.Arrays.fill(gigante, (byte) 'a');
		byte[] utf8Invalido = new byte[] { '{', '"', 'a', '"', ':', '"', (byte) 0xff, (byte) 0xfe, '"', '}' };
		for (String rota : ROTAS_POST) {
			assertThat(http("POST", API + URL + rota, tokenDoDono, gigante).status()).as("413 " + rota).isEqualTo(413);
			assertThat(http("POST", API + URL + rota, null, utf8Invalido).status()).as("400 antes do token " + rota).isEqualTo(400);
			assertThat(http("POST", API + URL + rota, tokenDoDono, utf8Invalido).status()).as("400 " + rota).isEqualTo(400);
		}
		assertThat(quantosLotes()).isZero();
	}

	@Test
	void ca16_21_string_unicode_sem_input_e_id_fora_da_faixa_422_nas_5_rotas_post() {
		for (String rota : List.of("/1/pausar", "/1/retomar", "/1/cancelar")) {
			assertThat(post(URL + rota.replace("/1/", "/0/"), null).status()).as(rota).isEqualTo(422);
			assertThat(post(URL + rota.replace("/1/", "/9223372036854775808/"), null).status()).isEqualTo(422);
			assertThat(post(URL + rota.replace("/1/", "/-1/"), null).status()).isEqualTo(422);
		}
		for (Object ruim : new Object[] { 0, -1, "9223372036854775808", 9223372036854775807L + 1.0 }) {
			assertThat(previa("numero_id", ruim).status()).as(String.valueOf(ruim)).isEqualTo(422);
			assertThat(criar("numero_id", ruim).status()).isEqualTo(422);
		}
		Resp r = post(URL, json(corpo()).replace("\"chave\":\"", "\"chave\":\"\\ud83d"));
		assertThat(r.status()).isEqualTo(422);
		assertThat(r.corpo()).doesNotContain("\"input\"");
	}
}
