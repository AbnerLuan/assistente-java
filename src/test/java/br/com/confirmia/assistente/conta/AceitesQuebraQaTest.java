package br.com.confirmia.assistente.conta;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.teste.BaseDaConta;

/** QA da C1 (CAC.5): aceites hostis, repetidos, simultaneos, de outro cliente, e a rota de termos publica. */
class AceitesQuebraQaTest extends BaseDaConta {

	private int statusOuExcecao(String metodo, String url, String token, String corpo) {
		try {
			return status(enviar(metodo, url, token, corpo));
		}
		catch (RuntimeException | Error e) {
			return -1;
		}
	}

	private static String umAceite(String documento, String versao) {
		return json("documentos", List.of(Map.of("documento", documento, "versao", versao)));
	}

	private ClienteCriado clienteLiberado(String nome, String email) {
		var c = criarCliente(nome, email);
		liberarDaTrocaDeSenha(c);
		return c;
	}

	@Test
	void cac5_versao_nao_vigente_documento_inexistente_e_tipos_errados_dao_422_sem_500() {
		var a = clienteLiberado("A", "a@exemplo.com.br");
		String token = tokenDoUsuarioNoCliente(a.usuarioId());
		var casos = new ArrayList<String>();
		for (String versao : List.of("0", "2", "1.0", "01", "1\u0000", "v1", "１", "1".repeat(31), "")) {
			casos.add(umAceite("termos-de-uso", versao));
		}
		for (String doc : List.of("TERMOS-DE-USO", "termos_de_uso", "../termos-de-uso", "termos-de-uso/1", "\u0000", "", "x".repeat(61), "termos-de-usó")) {
			casos.add(umAceite(doc, "1"));
		}
		casos.add("{\"documentos\":[{\"documento\":\"termos-de-uso\",\"versao\":1}]}");
		casos.add("{\"documentos\":[{\"documento\":1,\"versao\":\"1\"}]}");
		casos.add("{\"documentos\":[null]}");
		casos.add("{\"documentos\":null}");
		casos.add("{\"documentos\":[[]]}");
		casos.add("{\"documentos\":\"x\"}");
		for (String corpo : casos) {
			assertThat(statusOuExcecao("POST", "/api/conta/aceites", token, corpo)).as(corpo.replace("\u0000", "<NUL>")).isEqualTo(422);
		}
		assertThat(escalarNoCliente(a.clienteId(), Long.class, "SELECT count(*) FROM aceite")).isZero();
	}

	@Test
	void cac5_versao_com_espaco_nas_pontas_e_aparada_como_em_todo_o_painel_e_grava_a_versao_vigente() {
		var a = clienteLiberado("A", "a@exemplo.com.br");
		assertThat(status(enviar("POST", "/api/conta/aceites", tokenDoUsuarioNoCliente(a.usuarioId()), umAceite("termos-de-uso", " 1 ")))).isEqualTo(201);
		assertThat(escalarNoCliente(a.clienteId(), String.class, "SELECT versao FROM aceite")).isEqualTo("1");
	}

	@Test
	void cac5_mais_de_20_documentos_e_corpo_acima_de_1_mib_sao_recusados() {
		var a = clienteLiberado("A", "a@exemplo.com.br");
		String token = tokenDoUsuarioNoCliente(a.usuarioId());
		var muitos = new ArrayList<Map<String, String>>();
		for (int i = 0; i < 21; i++) {
			muitos.add(Map.of("documento", "termos-de-uso", "versao", "1"));
		}
		assertThat(statusOuExcecao("POST", "/api/conta/aceites", token, json("documentos", muitos))).isEqualTo(422);
		String enorme = json("documentos", List.of(Map.of("documento", "termos-de-uso", "versao", "1")), "lixo", "x".repeat(2 * 1024 * 1024));
		assertThat(statusOuExcecao("POST", "/api/conta/aceites", token, enorme)).isIn(413, 422);
		assertThat(statusOuExcecao("POST", "/api/equipe/clientes", tokenDaEquipe(),
				corpoDoCliente("x".repeat(2 * 1024 * 1024), "estetica", "Y", "g@exemplo.com.br")))
				.isIn(413, 422);
		assertThat(escalarNoCliente(a.clienteId(), Long.class, "SELECT count(*) FROM aceite")).isZero();
	}

	@Test
	void cac5_aceite_repetido_nao_da_500_e_o_historico_continua_legivel() {
		var a = clienteLiberado("A", "a@exemplo.com.br");
		String token = tokenDoUsuarioNoCliente(a.usuarioId());
		int primeiro = statusOuExcecao("POST", "/api/conta/aceites", token, umAceite("termos-de-uso", "1"));
		int segundo = statusOuExcecao("POST", "/api/conta/aceites", token, umAceite("termos-de-uso", "1"));
		assertThat(primeiro).isEqualTo(201);
		// a spec nao diz: idempotente (201 sem linha nova) ou 409; o que nao pode e 500 nem duas linhas ativas sem ninguem saber
		assertThat(segundo).as("segundo aceite igual").isIn(201, 409);
		long linhas = escalarNoCliente(a.clienteId(), Long.class, "SELECT count(*) FROM aceite WHERE documento = 'termos-de-uso' AND versao = '1'");
		assertThat(linhas).as("linhas de aceite para o mesmo documento e versao apos 2 pedidos").isEqualTo(1L);
		assertThat(corpo(obter("/api/conta/aceites", token))).hasSize(1);
	}

	@Test
	void cac5_oito_aceites_simultaneos_do_mesmo_documento_nao_dao_500() throws Exception {
		var a = clienteLiberado("A", "a@exemplo.com.br");
		String token = tokenDoUsuarioNoCliente(a.usuarioId());
		var largada = new CountDownLatch(1);
		var codigos = new ArrayList<Integer>();
		try (var executor = Executors.newFixedThreadPool(8)) {
			var futuros = new ArrayList<Future<Integer>>();
			for (int i = 0; i < 8; i++) {
				futuros.add(executor.submit(() -> {
					largada.await();
					return statusOuExcecao("POST", "/api/conta/aceites", token, umAceite("privacidade", "1"));
				}));
			}
			largada.countDown();
			for (var f : futuros) {
				codigos.add(f.get());
			}
		}
		assertThat(codigos).as(codigos.toString()).allMatch(c -> c == 201 || c == 409);
		assertThat(escalarNoCliente(a.clienteId(), Long.class, "SELECT count(*) FROM aceite WHERE documento = 'privacidade'"))
				.as("linhas gravadas por 8 cliques").isEqualTo(1L);
	}

	@Test
	void cac5_o_cliente_a_nao_ve_os_aceites_de_b_nem_por_parametro_cabecalho_ou_caminho() {
		var a = clienteLiberado("A", "a@exemplo.com.br");
		var b = clienteLiberado("B", "b@exemplo.com.br");
		assertThat(status(enviar("POST", "/api/conta/aceites", tokenDoUsuarioNoCliente(b.usuarioId()), umAceite("termo-de-risco-da-conexao", "1"))))
				.isEqualTo(201);
		String tokenA = tokenDoUsuarioNoCliente(a.usuarioId());
		for (String url : List.of("/api/conta/aceites", "/api/conta/aceites?cliente_id=" + b.clienteId(), "/api/conta/aceites?tenant_id=" + b.clienteId(),
				"/api/conta/aceites?cliente=" + b.clienteId() + "&id=" + b.clienteId(), "/api/conta/aceites/", "/api/conta/aceites;x=1")) {
			var r = obter(url, tokenA);
			if (status(r) == 200) {
				assertThat(corpo(r)).as(url).isEmpty();
			}
			else {
				assertThat(status(r)).as(url).isIn(400, 404, 405);
			}
		}
		var comCabecalho = enviar("GET", "/api/conta/aceites", tokenA, (String) null, Map.of("X-Cliente-Id", String.valueOf(b.clienteId()), "X-Tenant-Id",
				String.valueOf(b.clienteId())));
		assertThat(status(comCabecalho)).isEqualTo(200);
		assertThat(corpo(comCabecalho)).isEmpty();
		// o aceite que A grava nao aparece em B e o de B continua so em B
		assertThat(status(enviar("POST", "/api/conta/aceites", tokenA, umAceite("termo-do-teste", "1")))).isEqualTo(201);
		var deB = corpo(obter("/api/conta/aceites", tokenDoUsuarioNoCliente(b.usuarioId())));
		assertThat(deB).hasSize(1);
		assertThat(deB.get(0).get("documento").asString()).isEqualTo("termo-de-risco-da-conexao");
		// aceite manual do cliente A pela equipe nao vaza para B
		assertThat(status(enviar("POST", "/api/equipe/clientes/" + a.clienteId() + "/aceites", tokenDaEquipe(),
				json("documento", "contrato-de-servico", "versao", "1", "evidencia", "ok")))).isEqualTo(201);
		assertThat(corpo(obter("/api/conta/aceites", tokenDoUsuarioNoCliente(b.usuarioId())))).hasSize(1);
	}

	@Test
	void cac5_sem_token_vencido_ou_de_equipe_a_lista_de_aceites_nao_vaza() {
		var a = clienteLiberado("A", "a@exemplo.com.br");
		assertThat(statusOuExcecao("GET", "/api/conta/aceites", null, null)).isEqualTo(401);
		long agora = relogio.instant().getEpochSecond();
		String vencido = assinar(CABECALHO, "{\"sub\":\"u:" + a.usuarioId() + "\",\"v\":1,\"iat\":" + (agora - 7200) + ",\"exp\":" + (agora - 10) + "}",
				SEGREDO);
		assertThat(statusOuExcecao("GET", "/api/conta/aceites", vencido, null)).isEqualTo(401);
		assertThat(statusOuExcecao("POST", "/api/conta/aceites", vencido, umAceite("termos-de-uso", "1"))).isEqualTo(401);
		// a equipe sem acesso aberto fica no cliente da instalacao: nunca ve o aceite de A
		assertThat(status(enviar("POST", "/api/conta/aceites", tokenDoUsuarioNoCliente(a.usuarioId()), umAceite("termos-de-uso", "1")))).isEqualTo(201);
		var r = enviar("GET", "/api/conta/aceites", tokenDaEquipe(), (String) null);
		assertThat(status(r)).as(texto(r)).isIn(200, 403);
		if (status(r) == 200) {
			assertThat(corpo(r)).isEmpty();
		}
	}

	@Test
	void cac5_o_aceite_manual_resiste_a_id_hostil_evidencia_nul_e_unicode() {
		var a = clienteLiberado("A", "a@exemplo.com.br");
		String ok = json("documento", "contrato-de-servico", "versao", "1", "evidencia", "ok");
		for (String id : List.of("0", "-1", "abc", "1e3", "99999999999999999999", "%20", "1.5")) {
			assertThat(statusOuExcecao("POST", "/api/equipe/clientes/" + id + "/aceites", tokenDaEquipe(), ok)).as("id " + id).isIn(400, 404, 422);
		}
		long antes = escalarNoCliente(a.clienteId(), Long.class, "SELECT count(*) FROM aceite");
		assertThat(statusOuExcecao("POST", "/api/equipe/clientes/" + a.clienteId() + "/aceites", tokenDaEquipe(),
				json("documento", "contrato-de-servico", "versao", "1", "evidencia", "a\u0000b"))).as("NUL na evidencia").isEqualTo(422);
		assertThat(statusOuExcecao("POST", "/api/equipe/clientes/" + a.clienteId() + "/aceites", tokenDaEquipe(),
				json("documento", "contrato-de-servico", "versao", "1", "evidencia", "   "))).as("evidencia so de espacos").isEqualTo(422);
		assertThat(escalarNoCliente(a.clienteId(), Long.class, "SELECT count(*) FROM aceite")).isEqualTo(antes);
		String emojis = "😀".repeat(500);
		var r = enviar("POST", "/api/equipe/clientes/" + a.clienteId() + "/aceites", tokenDaEquipe(),
				json("documento", "contrato-de-servico", "versao", "1", "evidencia", emojis), Map.of("User-Agent", "Agente 日本語"));
		assertThat(status(r)).as("500 emojis (500 caracteres) cabem").isEqualTo(201);
		assertThat(escalarNoCliente(a.clienteId(), String.class, "SELECT evidencia FROM aceite WHERE origem = 'manual'")).isEqualTo(emojis);
		assertThat(
				escalarNoCliente(a.clienteId(), Long.class, "SELECT count(*) FROM aceite WHERE origem = 'manual' AND (agente IS NOT NULL OR ip IS NOT NULL)"))
				.as("o manual não grava ip nem agente (são da equipe, não de quem aceitou)").isZero();
		assertThat(statusOuExcecao("POST", "/api/equipe/clientes/" + a.clienteId() + "/aceites", tokenDaEquipe(),
				json("documento", "contrato-de-servico", "versao", "1", "evidencia", "😀".repeat(501)))).isEqualTo(422);
	}

	@Test
	void cac5_o_aceite_manual_do_documento_certo_grava_o_hash_do_texto_e_nao_o_que_o_corpo_mandar() {
		var a = clienteLiberado("A", "a@exemplo.com.br");
		var r = enviar("POST", "/api/equipe/clientes/" + a.clienteId() + "/aceites", tokenDaEquipe(),
				Map.of("documento", "contrato-de-servico", "versao", "1", "evidencia", "ok", "sha256", "forjado"));
		assertThat(status(r)).as("campo extra e 422").isEqualTo(422);
		assertThat(status(enviar("POST", "/api/conta/aceites", tokenDoUsuarioNoCliente(a.usuarioId()),
				"{\"documentos\":[{\"documento\":\"termos-de-uso\",\"versao\":\"1\",\"sha256\":\"forjado\"}]}"))).isEqualTo(422);
		assertThat(escalarNoCliente(a.clienteId(), Long.class, "SELECT count(*) FROM aceite")).isZero();
	}

	@Test
	void cac5_a_aplicacao_nao_consegue_update_nem_delete_em_aceite() {
		var a = clienteLiberado("A", "a@exemplo.com.br");
		assertThat(status(enviar("POST", "/api/conta/aceites", tokenDoUsuarioNoCliente(a.usuarioId()), umAceite("termos-de-uso", "1")))).isEqualTo(201);
		try (var c = br.com.confirmia.assistente.base.teste.PostgresDeTeste.compartilhado().poolSemClienteDaApp(java.time.ZoneId.of("UTC"))) {
			for (String sql : List.of("UPDATE aceite SET sha256 = 'x'", "DELETE FROM aceite", "TRUNCATE aceite")) {
				try (var con = c.getConnection(); var s = con.createStatement()) {
					s.execute("SELECT set_config('app.tenant_id', '" + a.clienteId() + "', false)");
					org.assertj.core.api.Assertions.assertThatThrownBy(() -> s.execute(sql)).as(sql).isInstanceOf(java.sql.SQLException.class);
				}
				catch (java.sql.SQLException e) {
					throw new IllegalStateException(e);
				}
			}
		}
		assertThat(escalarNoCliente(a.clienteId(), Long.class, "SELECT count(*) FROM aceite WHERE sha256 <> 'x'")).isEqualTo(1L);
	}

	// --- termos publicos ---

	@Test
	void cac4_termos_publicos_resistem_a_caminho_hostil_e_a_segmento_enorme() {
		for (String caminho : List.of("/api/conta/termos/termos-de-uso/1.md", "/api/conta/termos/TERMOS-DE-USO/1", "/api/conta/termos/termos-de-uso/1%20",
				"/api/conta/termos/termos-de-uso/%E2%82%AC", "/api/conta/termos/" + "x".repeat(10000) + "/1",
				"/api/conta/termos/termos-de-uso/" + "1".repeat(10000),
				"/api/conta/termos/termos-de-uso", "/api/conta/termos/termos-de-uso/1/extra", "/api/conta/termos/..%00/1", "/api/conta/termos/%2e%2e/1")) {
			int s = statusOuExcecao("GET", caminho, null, null);
			assertThat(s).as(caminho.length() > 100 ? "segmento enorme" : caminho).isIn(400, 404);
		}
		// o POST na lista publica nao existe
		assertThat(statusOuExcecao("POST", "/api/conta/termos", null, "{}")).isIn(401, 404, 405);
	}

	@Test
	void cac4_a_lista_de_termos_e_o_texto_sao_publicos_mesmo_com_token_vencido_ou_lixo() {
		for (String token : List.of("lixo", "")) {
			assertThat(statusOuExcecao("GET", "/api/conta/termos", token.isEmpty() ? null : token, null)).as("token " + token).isIn(200, 401);
		}
		var r = obter("/api/conta/termos", null);
		assertThat(status(r)).isEqualTo(200);
		assertThat(texto(r)).doesNotContain("senha").doesNotContain("evidencia");
		assertThat(r.getResponse().getHeader("Cache-Control")).as("cache da lista publica nao pode ser privado de sessao").doesNotContain("private");
	}
}
