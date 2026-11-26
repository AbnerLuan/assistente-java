package br.com.confirmia.assistente.equipe;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.MvcResult;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.TesteDaEquipe;

/**
 * As três rotas da equipe e o acesso a um cliente pela API (spec F4, F4b, D9 a D12, CAF4.18 a CAF4.21), nos dois perfis: a lista de clientes, a abertura (corpo, token,
 * validade), o modo {@code ver} só leitura, o {@code editar} com motivo, o fim do acesso (vencimento, {@code DELETE}, membro desativado), o que a sessão de acesso nunca faz
 * e a falha na auditoria. Relógio fixo; nenhum dado real.
 */
abstract class EquipeControllerBase extends TesteDaEquipe {

	private static final String ABERTURA = "/api/equipe/clientes/2/acesso";

	@BeforeEach
	void clientes() {
		criarCliente(2, "Cliente B", "suspenso");
		criarCliente(3, "Cliente C", "encerrado");
		criarCliente(4, "Cliente D", "ativo");
	}

	private String auditoriaDe(long cliente, String coluna) {
		return comoSuperusuario("SELECT string_agg(" + coluna + "::text, '|' ORDER BY id) FROM painel_auditoria WHERE tenant_id = " + cliente);
	}

	private String tokenDeAcesso(long cliente, String modo, String motivo) {
		var r = abrirAcesso(tokenDoDonoDaEquipe(), cliente, modo, motivo);
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		return tokenDaResposta(r);
	}

	private MvcResult usuarioNovo(String token, String login) {
		return pedirFora("POST", "/api/usuarios", token, JSON.writeValueAsString(mapa("login", login, "nome", "Novo", "permissoes", Map.of())));
	}

	// --- a lista (CAF4.21) ---

	@Test
	void caf4_21_a_lista_traz_todos_os_clientes_de_qualquer_situacao_por_id() {
		var r = obterFora("/api/equipe/clientes", tokenDoDonoDaEquipe());
		assertThat(status(r)).isEqualTo(200);
		assertThat(corpo(r).toString())
				.isEqualTo("[{\"id\":1,\"nome\":\"Cliente da instalação\",\"situacao\":\"ativo\"},{\"id\":2,\"nome\":\"Cliente B\",\"situacao\":\"suspenso\"},"
						+ "{\"id\":3,\"nome\":\"Cliente C\",\"situacao\":\"encerrado\"},{\"id\":4,\"nome\":\"Cliente D\",\"situacao\":\"ativo\"}]");
		long outro = criarMembro("bia.equipe");
		assertThat(corpo(obterFora("/api/equipe/clientes", tokenDoMembro(outro, 1))).size()).isEqualTo(4);
		assertThat(status(obterFora("/api/equipe/clientes", tokenDoDonoComIatDeAntes()))).as("o admin de antes da F4 vale como o dono").isEqualTo(200);
	}

	@Test
	void caf4_21_com_um_cliente_so_a_lista_tem_um() {
		comoSuperusuarioExecutar("DELETE FROM cliente WHERE id > 1");
		var r = obterFora("/api/equipe/clientes", tokenDoDonoDaEquipe());
		assertThat(corpo(r).size()).isEqualTo(1);
		assertThat(corpo(r).get(0).get("id").asLong()).isEqualTo(1);
	}

	private String tokenDoDonoComIatDeAntes() {
		return tokenDoDono();
	}

	// --- quem pode (D12) ---

	@Test
	void caf4_17_usuario_do_painel_recebe_403_master_nas_tres_rotas() {
		long usuario = criarUsuario("ana.painel", Map.of("conversas", "editar", "numeros", "editar"));
		String token = tokenDoUsuario(usuario);
		for (var chamada : List.of(new String[]{"GET", "/api/equipe/clientes"}, new String[]{"POST", ABERTURA},
				new String[]{"DELETE", "/api/equipe/acessos/1"})) {
			var r = pedirFora(chamada[0], chamada[1], token, chamada[0].equals("POST") ? "{\"modo\":\"ver\"}" : null);
			assertThat(status(r)).as(chamada[0] + " " + chamada[1]).isEqualTo(403);
			assertThat(corpo(r).get("detail").asString()).isEqualTo("master");
		}
		assertThat(comoSuperusuario("SELECT count(*) FROM equipe.acesso")).isEqualTo("0");
		assertThat(status(obterFora("/api/equipe/clientes", null))).isEqualTo(401);
	}

	// --- a abertura (D9) ---

	@Test
	void caf4_18_a_abertura_devolve_o_token_com_a_validade_de_60_minutos_e_grava_na_auditoria_do_cliente() {
		var r = abrirAcesso(tokenDoDonoDaEquipe(), 2, "ver", null);
		assertThat(status(r)).isEqualTo(201);
		var corpo = corpo(r);
		assertThat(corpo.propertyNames()).containsExactly("token", "expira_em", "cliente_id", "modo");
		assertThat(corpo.get("cliente_id").asLong()).isEqualTo(2);
		assertThat(corpo.get("modo").asString()).isEqualTo("ver");
		long exp = relogio.instant().plus(Duration.ofMinutes(60)).getEpochSecond();
		assertThat(corpo.get("expira_em").asString()).isEqualTo(java.time.Instant.ofEpochSecond(exp).toString());
		var claims = claims(corpo.get("token").asString());
		assertThat(claims.get("sub").asString()).isEqualTo("e:1");
		assertThat(claims.get("v").asLong()).isEqualTo(1);
		assertThat(claims.get("exp").asLong()).isEqualTo(exp);
		assertThat(claims.get("acs").asLong()).isEqualTo(1);
		assertThat(r.getResponse().getHeader("Cache-Control")).isEqualTo("no-store");
		assertThat(auditoriaDe(2, "login") + "|" + auditoriaDe(2, "metodo") + "|" + auditoriaDe(2, "rota") + "|" + auditoriaDe(2, "alvo") + "|"
				+ auditoriaDe(2, "status"))
				.isEqualTo("equipe:dono|POST|/api/equipe/clientes/{id}/acesso|{\"acesso_id\": 1}|201");
		assertThat(auditoriaDe(1, "id")).as("nem a abertura nem a requisição ficam na auditoria do cliente da instalação").isNull();
	}

	@Test
	void caf4_18_editar_exige_motivo_de_3_a_500_caracteres_e_ver_aceita_sem() {
		for (String motivo : new String[]{null, "", "  ", "ab", " ab ", "x".repeat(501)}) {
			var r = abrirAcesso(tokenDoDonoDaEquipe(), 2, "editar", motivo);
			assertThat(status(r)).as("motivo " + (motivo == null ? "nulo" : motivo.length() + " caracteres")).isEqualTo(422);
			assertThat(corpo(r).get("detail").get(0).get("loc").toString()).isEqualTo("[\"body\",\"motivo\"]");
		}
		assertThat(status(abrirAcesso(tokenDoDonoDaEquipe(), 2, "editar", "abc"))).isEqualTo(201);
		assertThat(status(abrirAcesso(tokenDoDonoDaEquipe(), 2, "editar", "x".repeat(500)))).isEqualTo(201);
		assertThat(status(abrirAcesso(tokenDoDonoDaEquipe(), 2, "ver", "motivo opcional"))).isEqualTo(201);
		assertThat(comoSuperusuario("SELECT count(*) FROM equipe.acesso")).as("os 422 não gravam acesso").isEqualTo("3");
	}

	@ParameterizedTest
	@ValueSource(strings = {"{}", "{\"modo\":\"apagar\"}", "{\"modo\":null}", "{\"modo\":1}", "{\"modo\":\"VER\"}", "{\"modo\":\"ver\",\"extra\":1}", "[]",
			"nao e json",
			"{\"modo\":\"ver\",\"motivo\":5}"})
	void caf4_18_corpo_invalido_da_422_e_nao_grava_acesso(String corpo) {
		var r = pedirFora("POST", ABERTURA, tokenDoDonoDaEquipe(), corpo);
		assertThat(status(r)).isEqualTo(422);
		assertThat(comoSuperusuario("SELECT count(*) FROM equipe.acesso")).isEqualTo("0");
	}

	@Test
	void caf4_18_cliente_inexistente_da_404_e_id_invalido_da_422() {
		assertThat(status(abrirAcesso(tokenDoDonoDaEquipe(), 99, "ver", null))).isEqualTo(404);
		for (String id : new String[]{"0", "-1", "abc", "9223372036854775808"}) {
			assertThat(status(pedirFora("POST", "/api/equipe/clientes/" + id + "/acesso", tokenDoDonoDaEquipe(), "{\"modo\":\"ver\"}"))).as(id).isEqualTo(422);
		}
		assertThat(comoSuperusuario("SELECT count(*) FROM equipe.acesso")).isEqualTo("0");
	}

	@Test
	void caf4_22_o_acesso_vale_em_cliente_suspenso_e_encerrado() {
		for (long cliente : new long[]{2, 3}) {
			String token = tokenDeAcesso(cliente, "ver", null);
			assertThat(status(obterFora("/api/eu", token))).as("cliente " + cliente).isEqualTo(200);
		}
	}

	// --- ver e editar (D11) ---

	@Test
	void caf4_18_acesso_ver_le_o_cliente_acessado_e_recusa_toda_escrita_com_somente_leitura_e_a_auditoria_grava() {
		PostgresDeTeste.compartilhado().semearComoDono(2, "INSERT INTO painel_usuario (id, login, nome, senha_hash, trocar_senha, criado_em, atualizado_em) "
				+ "VALUES (201, 'b.usuario', 'B', 'x', false, now(), now())");
		String token = tokenDeAcesso(2, "ver", null);
		var lista = obterFora("/api/usuarios", token);
		assertThat(status(lista)).isEqualTo(200);
		assertThat(texto(lista)).contains("b.usuario");
		for (var escrita : List.of(new String[]{"PUT", "/api/usuarios/201"}, new String[]{"DELETE", "/api/usuarios/201"},
				new String[]{"POST", "/api/usuarios/201/senha"},
				new String[]{"PATCH", "/api/numeros/1"})) {
			var r = pedirFora(escrita[0], escrita[1], token, escrita[0].equals("DELETE") ? null : "{}");
			assertThat(status(r)).as(escrita[0] + " " + escrita[1]).isEqualTo(403);
			assertThat(texto(r)).as(escrita[0]).isEqualTo("{\"detail\":\"somente_leitura\"}");
		}
		assertThat(status(usuarioNovo(token, "novo.usuario"))).isEqualTo(403);
		assertThat(comoSuperusuario("SELECT count(*) FROM painel_usuario WHERE tenant_id = 2")).as("nada muda em B").isEqualTo("1");
		// a recusa também fica na auditoria de B, com o login da equipe
		assertThat(auditoriaDe(2, "status")).isEqualTo("201|403|403|403|403|403");
		assertThat(auditoriaDe(2, "login")).isEqualTo("equipe:dono|equipe:dono|equipe:dono|equipe:dono|equipe:dono|equipe:dono");
	}

	@Test
	void caf4_18_acesso_editar_escreve_no_cliente_acessado_com_o_login_da_equipe() {
		String token = tokenDeAcesso(2, "editar", "corrigir o cadastro a pedido do cliente");
		var r = usuarioNovo(token, "criado.no.b");
		assertThat(status(r)).isEqualTo(201);
		assertThat(comoSuperusuario("SELECT tenant_id FROM painel_usuario WHERE login = 'criado.no.b'")).isEqualTo("2");
		assertThat(auditoriaDe(2, "rota")).isEqualTo("/api/equipe/clientes/{id}/acesso|/api/usuarios");
		assertThat(auditoriaDe(2, "login")).isEqualTo("equipe:dono|equipe:dono");
		assertThat(auditoriaDe(2, "status")).isEqualTo("201|201");
		assertThat(auditoriaDe(1, "id")).isNull();
		// o mesmo membro, sem acesso, escreve no cliente da instalação (como o dono de sempre)
		assertThat(status(usuarioNovo(tokenDoDonoDaEquipe(), "criado.no.a"))).isEqualTo(201);
		assertThat(comoSuperusuario("SELECT tenant_id FROM painel_usuario WHERE login = 'criado.no.a'")).isEqualTo("1");
	}

	// --- o fim do acesso (CAF4.19) ---

	@Test
	void caf4_19_passada_a_validade_o_pedido_seguinte_da_401() {
		String token = tokenDeAcesso(2, "ver", null);
		assertThat(status(obterFora("/api/eu", token))).isEqualTo(200);
		relogio.avancar(Duration.ofMinutes(59).plusSeconds(59));
		assertThat(status(obterFora("/api/eu", token))).isEqualTo(200);
		relogio.avancar(Duration.ofSeconds(1));
		assertThat(status(obterFora("/api/eu", token))).isEqualTo(401);
	}

	@Test
	void caf4_19_o_delete_encerra_o_acesso_e_grava_na_auditoria_do_cliente() {
		String token = tokenDeAcesso(2, "ver", null);
		var fim = pedirFora("DELETE", "/api/equipe/acessos/1", tokenDoDonoDaEquipe(), null);
		assertThat(status(fim)).isEqualTo(204);
		assertThat(status(obterFora("/api/eu", token))).isEqualTo(401);
		assertThat(auditoriaDe(2, "metodo")).isEqualTo("POST|DELETE");
		assertThat(auditoriaDe(2, "rota")).isEqualTo("/api/equipe/clientes/{id}/acesso|/api/equipe/acessos/{id}");
		assertThat(auditoriaDe(2, "status")).isEqualTo("201|204");
		assertThat(auditoriaDe(1, "id")).isNull();
		assertThat(status(pedirFora("DELETE", "/api/equipe/acessos/999", tokenDoDonoDaEquipe(), null))).as("não existe").isEqualTo(404);
	}

	@Test
	void caf4_19_o_delete_de_acesso_de_outro_membro_da_404() {
		long outro = criarMembro("bia.equipe");
		tokenDeAcesso(2, "ver", null);
		assertThat(status(pedirFora("DELETE", "/api/equipe/acessos/1", tokenDoMembro(outro, 1), null))).isEqualTo(404);
		assertThat(comoSuperusuario("SELECT count(*) FROM equipe.acesso WHERE encerrado_em IS NULL")).as("o acesso do dono segue aberto").isEqualTo("1");
	}

	@Test
	void caf4_19_membro_desativado_ou_com_a_versao_trocada_perde_o_acesso() {
		long bia = criarMembro("bia.equipe");
		var r = abrirAcesso(tokenDoMembro(bia, 1), 2, "ver", null);
		assertThat(status(r)).isEqualTo(201);
		String token = tokenDaResposta(r);
		assertThat(status(obterFora("/api/eu", token))).isEqualTo(200);
		naCamada("UPDATE equipe.membro SET versao_sessao = 2 WHERE id = " + bia);
		assertThat(status(obterFora("/api/eu", token))).as("versão trocada").isEqualTo(401);
		naCamada("UPDATE equipe.membro SET versao_sessao = 1, ativo = false WHERE id = " + bia);
		assertThat(status(obterFora("/api/eu", token))).as("membro desativado").isEqualTo(401);
	}

	@Test
	void caf4_19_o_renovar_com_token_de_acesso_da_401() {
		String token = tokenDeAcesso(2, "ver", null);
		assertThat(status(pedirFora("POST", "/api/auth/renovar", token, null))).isEqualTo(401);
		assertThat(status(pedirFora("POST", "/api/auth/renovar", tokenDoDonoDaEquipe(), null))).as("o do membro renova").isEqualTo(200);
	}

	@ParameterizedTest
	@ValueSource(strings = {"ver", "editar"})
	void caf4_19_dentro_do_acesso_passe_senha_e_outro_acesso_dao_403_master(String modo) {
		String token = tokenDeAcesso(2, modo, "motivo do teste");
		for (var chamada : List.of(new String[]{"POST", "/api/auth/passe", null},
				new String[]{"POST", "/api/auth/senha", "{\"senha_atual\":\"a\",\"senha_nova\":\"b\"}"},
				new String[]{"POST", "/api/equipe/clientes/3/acesso", "{\"modo\":\"ver\"}"}, new String[]{"DELETE", "/api/equipe/acessos/1", null},
				new String[]{"GET", "/api/equipe/clientes", null})) {
			var r = pedirFora(chamada[0], chamada[1], token, chamada[2]);
			assertThat(status(r)).as(modo + " " + chamada[0] + " " + chamada[1]).isEqualTo(403);
			assertThat(corpo(r).get("detail").asString()).as(modo + " " + chamada[1]).isEqualTo("master");
		}
		assertThat(comoSuperusuario("SELECT count(*) FROM equipe.acesso")).as("nenhum acesso novo").isEqualTo("1");
		assertThat(comoSuperusuario("SELECT versao_sessao FROM equipe.membro WHERE id = 1")).isEqualTo("1");
	}

	// --- falha na auditoria (CAF4.20) ---

	@Test
	void caf4_20_falha_ao_gravar_a_auditoria_do_cliente_da_500_sem_token_e_deixa_o_acesso_encerrado() {
		PostgresDeTeste.gatilho("falha_auditoria_do_acesso", "BEFORE INSERT", "painel_auditoria", null, "auditoria indisponivel");
		var r = abrirAcesso(tokenDoDonoDaEquipe(), 2, "ver", null);
		assertThat(status(r)).isEqualTo(500);
		assertThat(texto(r)).doesNotContain("token").doesNotContain("indisponivel");
		assertThat(comoSuperusuario("SELECT count(*) FROM equipe.acesso WHERE encerrado_em IS NOT NULL")).isEqualTo("1");
		assertThat(comoSuperusuario("SELECT count(*) FROM equipe.acesso WHERE encerrado_em IS NULL")).isEqualTo("0");
		assertThat(auditoriaDe(2, "id")).isNull();
	}

	@Test
	void a_recusa_nas_rotas_do_acesso_deixa_linha_na_auditoria_da_instalacao_do_membro() {
		assertThat(status(abrirAcesso(tokenDoDonoDaEquipe(), 99, "ver", null))).as("cliente que não existe").isEqualTo(404);
		assertThat(status(abrirAcesso(tokenDoDonoDaEquipe(), 2, "editar", null))).as("editar sem motivo").isEqualTo(422);
		assertThat(status(pedirFora("DELETE", "/api/equipe/acessos/999", tokenDoDonoDaEquipe(), null))).as("acesso que não existe").isEqualTo(404);
		assertThat(auditoriaDe(1, "status")).as("cada recusa deixa a sua linha, no cliente da instalação").isEqualTo("404|422|404");
		assertThat(auditoriaDe(1, "login")).isEqualTo("equipe:dono|equipe:dono|equipe:dono");
		assertThat(auditoriaDe(2, "id")).as("nada no cliente que seria acessado").isNull();
	}

	// --- tokens que não valem ---

	@Test
	void o_token_de_acesso_de_outro_membro_com_id_inexistente_ou_malformado_nao_vale() {
		long bia = criarMembro("bia.equipe");
		tokenDeAcesso(2, "ver", null);
		long exp = expiraEm(Duration.ofMinutes(30));
		assertThat(status(obterFora("/api/eu", tokenDeAcessoCru("e:" + bia, "1", 1, exp)))).as("acesso 1 é do dono, não da Bia").isEqualTo(401);
		assertThat(status(obterFora("/api/eu", tokenDeAcessoCru("e:1", "1", 999, exp)))).as("acesso que não existe").isEqualTo(401);
		assertThat(status(obterFora("/api/eu", tokenDeAcessoCru("e:1", "1", 0, exp)))).isEqualTo(401);
		assertThat(status(obterFora("/api/eu", tokenDeAcessoCru("e:1", "1", -1, exp)))).isEqualTo(401);
		assertThat(status(obterFora("/api/eu", tokenDeAcessoCru("e:1", null, 1, exp)))).as("sem versão").isEqualTo(401);
		assertThat(status(obterFora("/api/eu", tokenDeAcessoCru("e:1", "2", 1, exp)))).as("versão errada").isEqualTo(401);
		assertThat(status(obterFora("/api/eu", tokenDeAcessoCru("admin", null, 1, exp)))).as("o admin de antes nunca leva acesso").isEqualTo(401);
		assertThat(status(obterFora("/api/eu", tokenDeAcessoCru("e:1", "1", 1, exp)))).as("o certo vale").isEqualTo(200);
	}

	@Test
	void acs_num_token_de_usuario_e_ignorado_e_o_pedido_segue_como_usuario() {
		abrirAcesso(tokenDoDonoDaEquipe(), 2, "ver", null);
		long usuario = criarUsuario("ana.painel", Map.of("conversas", "ver"));
		String token = tokenDeAcessoCru("u:" + usuario, "1", 1, expiraEm(Duration.ofMinutes(30)));
		var r = obterFora("/api/eu", token);
		assertThat(status(r)).isEqualTo(200);
		assertThat(corpo(r).get("tipo").asString()).as("segue como usuário do cliente 1, não como a equipe no cliente 2").isEqualTo("usuario");
	}
}
