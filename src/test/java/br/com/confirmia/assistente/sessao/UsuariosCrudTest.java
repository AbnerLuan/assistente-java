package br.com.confirmia.assistente.sessao;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.MvcResult;

import tools.jackson.databind.JsonNode;

import br.com.confirmia.assistente.base.teste.Propaga;

/** CA04.9: GET/POST /api/usuarios, GET/PUT/DELETE /api/usuarios/{id}, POST /api/usuarios/{id}/senha. */
class UsuariosCrudTest extends BaseDeSessao {

	private MvcResult criar(String json) {
		return json("POST", "/api/usuarios", tokenDoDono(), json);
	}

	private MvcResult criar(Map<String, ?> corpo) {
		return json("POST", "/api/usuarios", tokenDoDono(), corpo);
	}

	private MvcResult atualizar(long id, String json) {
		return json("PUT", "/api/usuarios/" + id, tokenDoDono(), json);
	}

	// --- criar ---

	@Test
	void ca04_9_criar_normaliza_login_comeca_em_trocar_senha_e_nunca_devolve_hash() {
		// port: test_criar_normaliza_login_comeca_em_trocar_senha_e_nunca_devolve_hash
		var r = criar(mapa("login", "  Fulano.Silva@Empresa  ", "nome", "Fulano", "permissoes", Map.of()));
		assertThat(status(r)).isEqualTo(201);
		assertThat(cabecalho(r, "Cache-Control")).isEqualTo("no-store");
		var c = corpo(r);
		String provisoria = c.get("senha_provisoria").asString();
		assertThat(provisoria).matches("[A-Za-z0-9_-]{16}").isNotEqualTo(provisoria.toLowerCase());
		assertThat(c.get("login").asString()).isEqualTo("fulano.silva@empresa");
		assertThat(c.get("trocar_senha").asBoolean()).isTrue();
		assertThat(c.get("ativo").asBoolean()).isTrue();
		assertThat(c.get("permissoes").size()).isZero();
		assertThat(c.get("ultimo_login_em").isNull()).isTrue();
		assertThat(c.get("criado_em").asString()).isEqualTo(agoraLocal());
		assertThat(c.get("atualizado_em").asString()).isEqualTo(agoraLocal());
		assertThat(c.size()).isEqualTo(10);
		long id = c.get("id").asLong();
		for (var g : new MvcResult[]{obter("/api/usuarios", tokenDoDono()), obter("/api/usuarios/" + id, tokenDoDono())}) {
			assertThat(texto(g)).doesNotContain("senha_hash").doesNotContain("scrypt").doesNotContain(provisoria)
					.doesNotContain("versao_sessao");
		}
		assertThat(linhaDoUsuario(id).get("senha_hash").toString()).startsWith("scrypt$");
		assertThat(linhaDoUsuario(id).get("trocar_senha")).isEqualTo(1L);
	}

	@ParameterizedTest
	@ValueSource(strings = {"ab", "master", "MASTER", "fulânõ", "\\u212aelvin", "com espaço", "", "   ", "a/b", "a\\u0000b",
			"😀😀😀", "\\ud800abc"})
	void ca04_9_login_invalido_no_cadastro_da_422(String login) {
		// port: test_login_invalido_no_cadastro_da_422
		var r = criar("{\"login\": \"" + login + "\", \"nome\": \"X\", \"permissoes\": {}}");
		assertThat(status(r)).isEqualTo(422);
		assertThat(contar("SELECT count(*) FROM painel_usuario")).isZero();
	}

	@Test
	void ca04_9_login_de_61_caracteres_da_422_e_de_60_e_aceito() {
		// port: test_login_com_60_caracteres_e_aceito
		assertThat(status(criar(mapa("login", "a".repeat(61), "nome", "X")))).isEqualTo(422);
		assertThat(status(criar(mapa("login", "a".repeat(60), "nome", "X")))).isEqualTo(201);
	}

	@Test
	void ca04_9_mensagens_do_login_invalido_e_reservado() {
		var curto = criar(mapa("login", "ab", "nome", "X"));
		assertThat(corpo(curto).get("detail").get(0).get("loc").toString()).isEqualTo("[\"body\",\"login\"]");
		assertThat(corpo(curto).get("detail").get(0).get("msg").asString())
				.contains("o login tem de 3 a 60 caracteres: letras sem acento, dígitos e . _ @ -");
		var master = criar(mapa("login", "master", "nome", "X"));
		assertThat(corpo(master).get("detail").get(0).get("msg").asString()).contains("reservado ao administrador");
	}

	@Test
	void ca04_9_login_repetido_em_outra_caixa_da_409_no_post_e_no_put() {
		// port: test_login_repetido_em_outra_caixa_da_409
		criarPelaApi("fulano", Map.of());
		var r = criar(mapa("login", "FULANO", "nome", "X"));
		assertThat(status(r)).isEqualTo(409);
		assertThat(detalhe(r)).isEqualTo("Já existe um usuário com esse login");
		var outro = criarPelaApi("beltrano", Map.of());
		assertThat(status(atualizar(outro.id(), "{\"login\": \"Fulano\"}"))).isEqualTo(409);
		// o PUT com o próprio login (em outra caixa) é permitido: id IS NOT ?
		assertThat(status(atualizar(outro.id(), "{\"login\": \"BELTRANO\"}"))).isEqualTo(200);
	}

	@ParameterizedTest
	@CsvSource({"senha,\"xxxxxxxxxxxx\"", "senha_hash,\"scrypt$1\"", "trocar_senha,false", "versao_sessao,9", "id,5"})
	void ca04_9_campos_internos_nao_entram_pelo_cadastro_nem_pela_edicao(String campo, String valor) {
		// port: test_campos_internos_nao_entram_pelo_cadastro_nem_pela_edicao
		var r = criar("{\"login\": \"fulano\", \"nome\": \"F\", \"" + campo + "\": " + valor + "}");
		assertThat(status(r)).isEqualTo(422);
		assertThat(corpo(r).get("detail").get(0).get("msg").asString()).isEqualTo("Extra inputs are not permitted");
		var criado = criarPelaApi("beltrano", Map.of());
		assertThat(status(atualizar(criado.id(), "{\"" + campo + "\": " + valor + "}"))).isEqualTo(422);
		assertThat(linhaDoUsuario(criado.id()).get("trocar_senha")).isEqualTo(1L);
		assertThat(versaoDe(criado.id())).isEqualTo(1L);
	}

	@ParameterizedTest
	@ValueSource(strings = {"\"\"", "\"   \"", "null"})
	void ca04_9_nome_vazio_ou_nulo_da_422(String nome) {
		// port: test_nome_vazio_ou_grande_da_422
		assertThat(status(criar("{\"login\": \"fulano\", \"nome\": " + nome + "}"))).isEqualTo(422);
	}

	@Test
	void ca04_9_nome_de_100_passa_de_101_nao_conta_caracteres_e_e_aparado() {
		assertThat(status(criar(mapa("login", "fulano", "nome", "x".repeat(101))))).isEqualTo(422);
		assertThat(status(criar(mapa("login", "beltrano", "nome", "x".repeat(100))))).isEqualTo(201);
		// 100 emojis = 100 caracteres no Python
		assertThat(status(criar(mapa("login", "ciclano", "nome", "😀".repeat(100))))).isEqualTo(201);
		var r = criar(mapa("login", "dilano", "nome", "  Nome Aparado  "));
		assertThat(corpo(r).get("nome").asString()).isEqualTo("Nome Aparado");
	}

	@Test
	void ca04_9_unicode_no_nome_e_preservado() {
		// port: test_unicode_no_nome_e_preservado
		String nome = "José 😀 ‮مرحبا";
		var criado = criar(mapa("login", "fulano", "nome", nome));
		long id = corpo(criado).get("id").asLong();
		assertThat(corpo(obter("/api/usuarios/" + id, tokenDoDono())).get("nome").asString()).isEqualTo(nome);
	}

	@Test
	void ca04_9_faltando_campos_obrigatorios_ou_corpo_nao_objeto_da_422() {
		assertThat(status(criar("{}"))).isEqualTo(422);
		assertThat(corpo(criar("{\"nome\": \"X\"}")).get("detail").get(0).get("msg").asString()).isEqualTo("Field required");
		assertThat(status(criar("[]"))).isEqualTo(422);
		assertThat(status(criar("{\"login\": \"fulano\", \"nome\": \"F\", \"ativo\": null}"))).isEqualTo(422);
		assertThat(status(criar("{\"login\": \"fulano\", \"nome\": \"F\", \"permissoes\": null}"))).isEqualTo(422);
	}

	@Test
	void ca04_9_criar_inativo_e_com_permissoes_validas_e_nenhum_nao_grava_linha() {
		var r = criar(mapa("login", "fulano", "nome", "F", "ativo", false, "permissoes",
				mapa("numeros", "ver", "custos", "ver", "logs", "nenhum")));
		assertThat(status(r)).isEqualTo(201);
		var c = corpo(r);
		assertThat(c.get("ativo").asBoolean()).isFalse();
		assertThat(c.get("permissoes")).isEqualTo(JSON.readTree("{\"custos\":\"ver\",\"numeros\":\"ver\"}"));
		assertThat(contar("SELECT count(*) FROM painel_permissao WHERE usuario_id = " + c.get("id").asLong()))
				.isEqualTo(2);
	}

	@ParameterizedTest
	@ValueSource(strings = {"{\"custos\": \"editar\"}", "{\"funcao_inventada\": \"ver\"}", "{\"numeros\": \"tudo\"}",
			"{\"numeros\": null}", "{\"numeros\": 1}", "{\"\": \"ver\"}", "{\"numeros\\u0000\": \"ver\"}",
			"{\"atendimento_config\": \"editar\"}", "{\"atendimento_conversas\": \"ver\"}"})
	void ca04_9_grade_invalida_da_422_e_nao_cria_nada(String grade) {
		// port: test_grade_invalida_da_422; test_ca13_3_no_pessoal_funcao_do_atendimento_da_422
		assertThat(status(criar("{\"login\": \"fulano\", \"nome\": \"F\", \"permissoes\": " + grade + "}"))).isEqualTo(422);
		assertThat(contar("SELECT count(*) FROM painel_usuario")).isZero();
	}

	@Test
	void ca04_9_mensagens_da_grade_invalida() {
		var fora = criar(mapa("login", "fulano", "nome", "F", "permissoes", mapa("atendimento_config", "ver")));
		assertThat(detalhe(fora)).startsWith("Funções que não existem neste painel: ['atendimento_config']. Existem: [");
		assertThat(detalhe(fora)).contains("'numeros'").contains("'agentes'").contains("'logs'")
				.doesNotContain("'atendimento_fila'");
		var nivel = criar(mapa("login", "fulano", "nome", "F", "permissoes", mapa("custos", "editar")));
		assertThat(detalhe(nivel)).isEqualTo("A função custos não tem o nível editar: use nenhum ou ver");
		var duplo = criar(mapa("login", "fulano", "nome", "F", "permissoes", mapa("numeros", "tudo")));
		assertThat(status(duplo)).isEqualTo(422);
	}

	@Test
	void ca04_9_a_grade_e_validada_antes_do_login_repetido() {
		criarPelaApi("fulano", Map.of());
		var r = criar(mapa("login", "fulano", "nome", "F", "permissoes", mapa("custos", "editar")));
		assertThat(status(r)).isEqualTo(422);
	}

	@Test
	void ca04_9_provisorias_diferentes_e_nunca_iguais_ao_login() {
		// port: test_provisorias_diferentes_e_nunca_iguais_ao_login
		var vistas = new java.util.HashSet<String>();
		for (int i = 0; i < 5; i++) {
			var c = criarPelaApi("user" + i, Map.of());
			assertThat(c.provisoria().toLowerCase()).isNotEqualTo("user" + i);
			vistas.add(c.provisoria());
		}
		assertThat(vistas).hasSize(5);
	}

	@Test
	void ca04_9_criar_o_mesmo_login_em_paralelo_gera_um_so() throws Exception {
		// port: test_criar_o_mesmo_login_em_paralelo_gera_um_so
		var pool = Executors.newFixedThreadPool(5);
		var largada = new CountDownLatch(1);
		var futuros = new ArrayList<Future<Integer>>();
		String dono = tokenDoDono();
		for (int i = 0; i < 5; i++) {
			futuros.add(pool.submit(Propaga.call(() -> {
				largada.await();
				return status(json("POST", "/api/usuarios", dono, mapa("login", "duplo", "nome", "D")));
			})));
		}
		largada.countDown();
		List<Integer> codigos = new ArrayList<>();
		for (var f : futuros) {
			codigos.add(f.get());
		}
		pool.shutdownNow();
		assertThat(codigos.stream().sorted().toList()).containsExactly(201, 409, 409, 409, 409);
		assertThat(contar("SELECT count(*) FROM painel_usuario WHERE login = 'duplo'")).isEqualTo(1);
	}

	// --- listar e ver ---

	@Test
	void ca04_9_listar_ordena_por_login_e_vazio_e_lista() {
		assertThat(corpo(obter("/api/usuarios", tokenDoDono())).isArray()).isTrue();
		assertThat(corpo(obter("/api/usuarios", tokenDoDono())).size()).isZero();
		criarPelaApi("carlos.x", Map.of());
		criarPelaApi("ana.x", Map.of());
		criarPelaApi("bob.x", Map.of());
		var l = corpo(obter("/api/usuarios", tokenDoDono()));
		assertThat(List.of(l.get(0).get("login").asString(), l.get(1).get("login").asString(),
				l.get(2).get("login").asString())).containsExactly("ana.x", "bob.x", "carlos.x");
	}

	@Test
	void ca04_9_ver_um_usuario_devolve_o_mesmo_objeto_da_lista() {
		var c = criarPelaApi("ana.x", Map.of("numeros", "ver"));
		var um = corpo(obter("/api/usuarios/" + c.id(), tokenDoDono()));
		assertThat(corpo(obter("/api/usuarios", tokenDoDono())).get(0)).isEqualTo(um);
		assertThat(um.get("permissoes")).isEqualTo(JSON.readTree("{\"numeros\":\"ver\"}"));
		assertThat(um.has("senha_provisoria")).isFalse();
	}

	@ParameterizedTest
	@CsvSource({"GET,", "PUT,", "DELETE,", "POST,/senha"})
	void ca04_9_usuario_inexistente_da_404_e_id_invalido_da_422(String metodo, String sufixo) {
		// port: test_usuario_inexistente_da_404_e_id_invalido_da_422
		String s = sufixo == null ? "" : sufixo;
		String corpo = metodo.equals("PUT") ? "{\"nome\": \"X\"}" : null;
		for (String id : new String[]{"999999"}) {
			var r = corpo == null ? semCorpo(metodo, "/api/usuarios/" + id + s, tokenDoDono())
					: json(metodo, "/api/usuarios/" + id + s, tokenDoDono(), corpo);
			assertThat(status(r)).isEqualTo(404);
			assertThat(detalhe(r)).isEqualTo("Usuário não encontrado");
		}
		for (String id : new String[]{"0", "-1", "abc", String.valueOf(Long.MAX_VALUE).replace("7", "8"),
				"18446744073709551616"}) {
			var r = corpo == null ? semCorpo(metodo, "/api/usuarios/" + id + s, tokenDoDono())
					: json(metodo, "/api/usuarios/" + id + s, tokenDoDono(), corpo);
			assertThat(status(r)).as(id).isEqualTo(422);
		}
		var maximo = corpo == null ? semCorpo(metodo, "/api/usuarios/" + Long.MAX_VALUE + s, tokenDoDono())
				: json(metodo, "/api/usuarios/" + Long.MAX_VALUE + s, tokenDoDono(), corpo);
		assertThat(status(maximo)).isEqualTo(404);
	}

	// --- editar ---

	@Test
	void ca04_9_put_parcial_nao_mexe_no_que_nao_veio() {
		// port: test_put_parcial_nao_mexe_no_que_nao_veio
		var c = criarPelaApi("fulano", Map.of("numeros", "ver", "custos", "ver"));
		var r = atualizar(c.id(), "{\"nome\": \"Fulano de Tal\"}");
		assertThat(status(r)).isEqualTo(200);
		assertThat(corpo(r).get("permissoes")).isEqualTo(JSON.readTree("{\"custos\":\"ver\",\"numeros\":\"ver\"}"));
		var r2 = atualizar(c.id(), "{\"permissoes\": {\"numeros\": \"nenhum\"}}");
		assertThat(corpo(r2).get("permissoes").size()).isZero();
		assertThat(corpo(r2).get("nome").asString()).isEqualTo("Fulano de Tal");
		assertThat(corpo(r2).get("login").asString()).isEqualTo("fulano");
	}

	@Test
	void ca04_9_put_vazio_nao_muda_nada_nem_o_atualizado_em() {
		var c = criarPelaApi("fulano", Map.of("numeros", "ver"));
		relogio.avancar(java.time.Duration.ofHours(2));
		var antes = linhaDoUsuario(c.id());
		var r = atualizar(c.id(), "{}");
		assertThat(status(r)).isEqualTo(200);
		assertThat(linhaDoUsuario(c.id())).isEqualTo(antes);
	}

	@Test
	void ca04_9_put_muda_nome_login_e_atualizado_em() {
		var c = criarPelaApi("fulano", Map.of());
		relogio.avancar(java.time.Duration.ofHours(2));
		var r = atualizar(c.id(), "{\"login\": \"  NOVO.Login \", \"nome\": \"Outro\"}");
		assertThat(status(r)).isEqualTo(200);
		assertThat(corpo(r).get("login").asString()).isEqualTo("novo.login");
		assertThat(corpo(r).get("atualizado_em").asString()).isEqualTo(agoraLocal());
		assertThat(corpo(r).get("criado_em").asString()).isNotEqualTo(agoraLocal());
		assertThat(versaoDe(c.id())).isEqualTo(1L);
	}

	@ParameterizedTest
	@ValueSource(strings = {"{\"login\": null}", "{\"nome\": null}", "{\"ativo\": null}", "{\"permissoes\": null}",
			"{\"nome\": \"\"}", "{\"login\": \"master\"}", "{\"permissoes\": {\"custos\": \"editar\"}}"})
	void ca04_9_put_com_null_ou_invalido_da_422_e_nao_altera(String corpoPut) {
		var c = criarPelaApi("fulano", Map.of("numeros", "ver"));
		var antes = linhaDoUsuario(c.id());
		assertThat(status(atualizar(c.id(), corpoPut))).isEqualTo(422);
		assertThat(linhaDoUsuario(c.id())).isEqualTo(antes);
	}

	@Test
	void ca04_9_desativar_incrementa_versao_so_na_transicao_de_ativo_para_inativo() {
		// port: test_ca13_5_desativar_derruba_a_sessao_no_pedido_seguinte_e_reativar_nao_ressuscita
		var p = prontoPelaApi("fulano", Map.of("numeros", "ver"));
		assertThat(status(obter("/api/numeros", p.token()))).isEqualTo(200);
		long v0 = versaoDe(p.id());
		assertThat(status(atualizar(p.id(), "{\"ativo\": false}"))).isEqualTo(200);
		assertThat(versaoDe(p.id())).isEqualTo(v0 + 1);
		assertThat(status(obter("/api/numeros", p.token()))).isEqualTo(401);
		assertThat(status(obter("/api/eu", p.token()))).isEqualTo(401);
		var r = entrar("fulano", p.senha());
		assertThat(status(r)).isEqualTo(401);
		assertThat(detalhe(r)).isEqualTo(ERRO_LOGIN);
		// já inativo: desativar de novo não incrementa; reativar também não
		atualizar(p.id(), "{\"ativo\": false}");
		assertThat(versaoDe(p.id())).isEqualTo(v0 + 1);
		atualizar(p.id(), "{\"ativo\": true}");
		assertThat(versaoDe(p.id())).isEqualTo(v0 + 1);
		assertThat(status(obter("/api/numeros", p.token()))).isEqualTo(401);
		assertThat(status(obter("/api/numeros", tokenDe(entrar("fulano", p.senha(), ip(2)))))).isEqualTo(200);
	}

	@Test
	void ca04_9_editar_nome_ou_permissoes_nao_derruba_a_sessao_e_vale_no_pedido_seguinte() {
		// port: test_ca13_5_mudar_permissoes_vale_no_pedido_seguinte_sem_novo_login
		var p = prontoPelaApi("fulano", Map.of("numeros", "ver"));
		long v0 = versaoDe(p.id());
		assertThat(status(obter("/api/numeros", p.token()))).isEqualTo(200);
		assertThat(status(obter("/api/logs", p.token()))).isEqualTo(403);
		atualizar(p.id(), "{\"nome\": \"Novo\", \"permissoes\": {\"logs\": \"ver\"}}");
		assertThat(versaoDe(p.id())).isEqualTo(v0);
		assertThat(status(obter("/api/numeros", p.token()))).isEqualTo(403);
		assertThat(status(obter("/api/logs", p.token()))).isEqualTo(200);
		assertThat(corpo(obter("/api/eu", p.token())).get("permissoes")).isEqualTo(JSON.readTree("{\"logs\":\"ver\"}"));
	}

	// --- excluir e redefinir ---

	@Test
	void ca04_9_excluir_da_204_sem_corpo_apaga_permissoes_derruba_a_sessao_e_o_id_nao_volta() {
		// port: test_exclusao_com_sessao_aberta_da_401_e_a_auditoria_antiga_fica_com_o_login
		var p = prontoPelaApi("ciclano", Map.of("numeros", "editar"));
		var r = semCorpo("DELETE", "/api/usuarios/" + p.id(), tokenDoDono());
		assertThat(status(r)).isEqualTo(204);
		assertThat(texto(r)).isEmpty();
		assertThat(contar("SELECT count(*) FROM painel_permissao WHERE usuario_id = " + p.id())).isZero();
		assertThat(linhaDoUsuario(p.id())).isNull();
		assertThat(status(obter("/api/numeros", p.token()))).isEqualTo(401);
		assertThat(status(semCorpo("DELETE", "/api/usuarios/" + p.id(), tokenDoDono()))).isEqualTo(404);
		var novo = criarPelaApi("ciclano", Map.of());
		assertThat(novo.id()).isNotEqualTo(p.id());
		assertThat(status(obter("/api/numeros", p.token()))).isEqualTo(401);
	}

	@Test
	void ca04_9_excluir_mantem_a_auditoria_com_o_login_e_o_leitor_ainda_acha() {
		var p = prontoPelaApi("ciclano", Map.of("numeros", "editar"));
		var antes = auditoriaTodas().stream().filter(l -> Long.valueOf(p.id()).equals(l.get("usuario_id"))).toList();
		assertThat(antes).isNotEmpty().allSatisfy(l -> assertThat(l.get("login")).isEqualTo("ciclano"));
		semCorpo("DELETE", "/api/usuarios/" + p.id(), tokenDoDono());
		var depois = auditoriaTodas().stream().filter(l -> Long.valueOf(p.id()).equals(l.get("usuario_id"))).toList();
		assertThat(depois).isEqualTo(antes);
		var itens = corpo(obter("/api/auditoria?usuario=" + p.id(), tokenDoDono())).get("itens");
		assertThat(itens.size()).isEqualTo(antes.size());
	}

	@Test
	void ca04_9_redefinir_a_senha_derruba_gera_provisoria_e_leva_a_troca() {
		// port: test_ca13_5_redefinir_a_senha_derruba_e_a_provisoria_leva_a_troca
		var p = prontoPelaApi("fulano", Map.of("numeros", "ver"));
		long v0 = versaoDe(p.id());
		var r = semCorpo("POST", "/api/usuarios/" + p.id() + "/senha", tokenDoDono());
		assertThat(status(r)).isEqualTo(200);
		assertThat(cabecalho(r, "Cache-Control")).isEqualTo("no-store");
		assertThat(corpo(r).size()).isEqualTo(1);
		String nova = corpo(r).get("senha_provisoria").asString();
		assertThat(nova).matches("[A-Za-z0-9_-]{16}");
		assertThat(versaoDe(p.id())).isEqualTo(v0 + 1);
		assertThat(linhaDoUsuario(p.id()).get("trocar_senha")).isEqualTo(1L);
		assertThat(status(obter("/api/numeros", p.token()))).isEqualTo(401);
		assertThat(status(entrar("fulano", p.senha(), ip(1)))).isEqualTo(401);
		String tok2 = tokenDe(entrar("fulano", nova, ip(2)));
		assertThat(corpo(obter("/api/eu", tok2)).get("trocar_senha").asBoolean()).isTrue();
		var bloqueado = obter("/api/numeros", tok2);
		assertThat(status(bloqueado)).isEqualTo(403);
		assertThat(detalhe(bloqueado)).isEqualTo("trocar_senha");
	}

	@Test
	void ca04_9_redefinir_a_senha_de_usuario_inativo_funciona_e_o_hash_muda() {
		long id = criarComHash("fulano", HASH_PY, 0, 1, 0, Map.of());
		var r = semCorpo("POST", "/api/usuarios/" + id + "/senha", tokenDoDono());
		assertThat(status(r)).isEqualTo(200);
		assertThat(linhaDoUsuario(id).get("senha_hash")).isNotEqualTo(HASH_PY);
		assertThat(versaoDe(id)).isEqualTo(2L);
	}

	// --- só o dono ---

	@Test
	void ca04_9_usuario_nao_dono_recebe_403_master_em_todas_e_nada_muda() {
		// port: test_usuario_nao_se_da_permissao_nem_muda_o_proprio_ativo
		long id = criarUsuario("gestor", Map.of("numeros", "editar", "logs", "ver", "custos", "ver"));
		String tok = tokenDoUsuarioComIat(id, 1);
		long outro = criarUsuario("outro", Map.of());
		String[][] tentativas = {{"PUT", "/api/usuarios/" + id, "{\"permissoes\": {\"numeros\": \"editar\"}}"},
				{"PUT", "/api/usuarios/" + id, "{\"ativo\": false}"}, {"PUT", "/api/usuarios/" + id, "{\"ativo\": true}"},
				{"POST", "/api/usuarios/" + id + "/senha", null}, {"DELETE", "/api/usuarios/" + id, null},
				{"DELETE", "/api/usuarios/" + outro, null},
				{"POST", "/api/usuarios", "{\"login\": \"comparsa\", \"nome\": \"C\"}"},
				{"GET", "/api/usuarios", null}, {"GET", "/api/usuarios/" + id, null}, {"GET", "/api/auditoria", null}};
		var antes = linhaDoUsuario(id);
		for (String[] t : tentativas) {
			var r = t[2] == null ? semCorpo(t[0], t[1], tok) : json(t[0], t[1], tok, t[2]);
			assertThat(status(r)).as(t[0] + " " + t[1]).isEqualTo(403);
			assertThat(corpo(r).toString()).isEqualTo("{\"detail\":\"master\"}");
		}
		assertThat(linhaDoUsuario(id)).isEqualTo(antes);
		assertThat(contar("SELECT count(*) FROM painel_usuario")).isEqualTo(2);
	}

	@Test
	void ca04_9_para_o_nao_dono_o_403_vem_antes_da_validacao_do_modelo_e_do_json_invalido() {
		// FI-1, regra 4: token e permissão vêm antes do corpo (JSON e modelo)
		long id = criarUsuario("gestor", Map.of());
		String tok = tokenDoUsuarioComIat(id, 1);
		assertThat(status(json("POST", "/api/usuarios", tok, "{}"))).isEqualTo(403);
		var ruim = json("POST", "/api/usuarios", tok, "{");
		assertThat(status(ruim)).isEqualTo(403);
		var donoComJsonRuim = json("POST", "/api/usuarios", tokenDoDono(), "{");
		assertThat(status(donoComJsonRuim)).isEqualTo(422);
		assertThat(corpo(donoComJsonRuim).get("detail").get(0).get("msg").asString()).isEqualTo("JSON decode error");
	}

	@Test
	void ca04_9_sem_token_401_em_todas() {
		for (String[] t : new String[][]{{"GET", "/api/usuarios"}, {"POST", "/api/usuarios"},
				{"GET", "/api/usuarios/1"}, {"PUT", "/api/usuarios/1"}, {"DELETE", "/api/usuarios/1"},
				{"POST", "/api/usuarios/1/senha"}, {"GET", "/api/auditoria"}}) {
			var r = t[0].equals("GET") || t[0].equals("DELETE") ? semCorpo(t[0], t[1], null)
					: json(t[0], t[1], null, "{}");
			assertThat(status(r)).as(t[0] + " " + t[1]).isEqualTo(401);
		}
	}

	@Test
	void ca04_9_segredos_nunca_em_resposta_log_ou_auditoria() {
		// port: test_ca13_8_senhas_e_hash_nunca_em_resposta_log_ou_auditoria
		var c = criarPelaApi("fulano", Map.of());
		var textos = new StringBuilder();
		String tok = tokenDe(entrar("fulano", c.provisoria()));
		textos.append(texto(obter("/api/eu", tok)));
		var troca = json("POST", "/api/auth/senha", tok, mapa("senha_atual", c.provisoria(), "senha_nova", SENHA_NOVA));
		textos.append(texto(troca));
		String redef = corpo(semCorpo("POST", "/api/usuarios/" + c.id() + "/senha", tokenDoDono())).get("senha_provisoria")
				.asString();
		entrar("fulano", "senha-errada-qualquer");
		for (String url : new String[]{"/api/usuarios", "/api/usuarios/" + c.id(), "/api/auditoria", "/api/eu"}) {
			textos.append(texto(obter(url, tokenDoDono())));
		}
		String hash = linhaDoUsuario(c.id()).get("senha_hash").toString();
		String[] partes = hash.split("\\$");
		textos.append(auditoriaTodas());
		for (String segredo : new String[]{c.provisoria(), SENHA_NOVA, redef, "senha-errada-qualquer", hash, partes[4],
				partes[5], "senha_hash"}) {
			assertThat(textos.toString()).as(segredo).doesNotContain(segredo);
		}
	}
}
