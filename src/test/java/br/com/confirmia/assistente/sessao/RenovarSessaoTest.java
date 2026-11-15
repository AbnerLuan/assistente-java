package br.com.confirmia.assistente.sessao;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigInteger;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.MvcResult;

import tools.jackson.databind.JsonNode;

/** CA04.6: POST /api/auth/renovar; portado de test_spec41_renovar.py (31 testes). */
class RenovarSessaoTest extends BaseDeSessao {

	private static final String URL = "/api/auth/renovar";
	private static final long SETE_DIAS = 7 * 24 * 3600L;

	private MvcResult renovar(String token) {
		return semCorpo("POST", URL, token);
	}

	private Map<String, Object> admin() {
		return padrao("admin", null);
	}

	private String assinar(Map<String, Object> m) {
		return assinarMapa(m);
	}

	private String tokenComLogin(long login) {
		var m = admin();
		m.put("login", login);
		return assinar(m);
	}

	private String tokenComExpiracao(Map<String, Object> m, long deslocamento) {
		m.put("exp", agoraEpoch() + deslocamento);
		return assinar(m);
	}

	@Test
	void ca04_6_devolve_token_novo_que_funciona_com_exp_posterior_e_mesmo_sub() {
		// port: test_ca41_12_devolve_token_novo_que_funciona_com_exp_posterior_e_mesmo_sub
		var m = admin();
		String antigo = tokenComExpiracao(m, 600);
		var r = renovar(antigo);
		assertThat(status(r)).isEqualTo(200);
		assertThat(corpo(r).size()).isEqualTo(2);
		var novo = claims(corpo(r).get("token").asString());
		assertThat(novo.get("sub").asString()).isEqualTo("admin");
		assertThat(novo.get("exp").asLong()).isGreaterThan(claims(antigo).get("exp").asLong());
		assertThat(novo.get("exp").asLong()).isEqualTo(agoraEpoch() + 12 * 3600);
		assertThat(novo.get("iat").asLong()).isEqualTo(agoraEpoch());
		assertThat(corpo(r).get("expira_em").asString())
			.isEqualTo(DateTimeFormatter.ISO_INSTANT.format(Instant.ofEpochSecond(novo.get("exp").asLong())))
			.endsWith("Z");
		assertThat(status(obter("/api/eu", corpo(r).get("token").asString()))).isEqualTo(200);
	}

	@Test
	void ca04_6_o_token_antigo_continua_valendo_ate_expirar() {
		// port: test_ca41_12_o_token_antigo_continua_valendo_ate_expirar
		String antigo = tokenDoDonoComIat();
		assertThat(status(renovar(antigo))).isEqualTo(200);
		assertThat(status(obter("/api/eu", antigo))).isEqualTo(200);
	}

	@Test
	void ca04_6_renovar_com_o_token_de_longa_duracao_do_dono() {
		// port: test_ca41_12_renovar_com_o_header_do_dono_de_longa_duracao
		var m = admin();
		assertThat(status(renovar(tokenComExpiracao(m, 365 * 24 * 3600L)))).isEqualTo(200);
	}

	@Test
	void ca04_6_usuario_mantem_sub_e_versao_e_o_novo_token_vale() {
		// port: test_ca41_12_usuario_do_painel_mantem_sub_e_versao
		long id = criarUsuario("renovador", Map.of(), 3, 1, 0);
		var r = renovar(tokenDoUsuarioComIat(id, 3));
		assertThat(status(r)).isEqualTo(200);
		var novo = claims(corpo(r).get("token").asString());
		assertThat(novo.get("sub").asString()).isEqualTo("u:" + id);
		assertThat(novo.get("v").asLong()).isEqualTo(3);
		assertThat(status(obter("/api/eu", corpo(r).get("token").asString()))).isEqualTo(200);
	}

	@Test
	void ca04_6_usuario_sem_nenhuma_permissao_renova() {
		// port: test_ca41_12_usuario_sem_nenhuma_permissao_renova
		long id = criarUsuario("sem_nada", Map.of());
		assertThat(status(renovar(tokenDoUsuarioComIat(id, 1)))).isEqualTo(200);
	}

	@Test
	void ca04_6_usuario_obrigado_a_trocar_a_senha_nao_renova() {
		// port: test_ca41_12_usuario_obrigado_a_trocar_a_senha_nao_renova
		long id = criarUsuario("trocando", Map.of(), 1, 1, 1);
		var r = renovar(tokenDoUsuarioComIat(id, 1));
		assertThat(status(r)).isEqualTo(403);
		assertThat(detalhe(r)).isEqualTo("trocar_senha");
	}

	@Test
	void ca04_6_sem_token_401() {
		// port: test_ca41_12_sem_token_401
		assertThat(status(renovar(null))).isEqualTo(401);
		assertThat(status(enviar("POST", URL, null, null, null, null))).isEqualTo(401);
		var b = org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(URL).header("Authorization", "");
		assertThat(status(chamar(b))).isEqualTo(401);
		assertThat(status(renovar(""))).isEqualTo(401);
	}

	@ParameterizedTest
	@ValueSource(strings = { "abc", "a.b.c", "Basic xyz" })
	void ca04_6_token_malformado_401(String lixo) {
		// port: test_ca41_12_token_malformado_401
		var puro = org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(URL)
			.header("Authorization", lixo);
		assertThat(status(chamar(puro))).isEqualTo(401);
		assertThat(status(renovar(lixo))).isEqualTo(401);
	}

	@Test
	void ca04_6_token_expirado_401() {
		// port: test_ca41_12_token_expirado_401
		assertThat(status(renovar(tokenComExpiracao(admin(), -5)))).isEqualTo(401);
		assertThat(status(renovar(tokenComExpiracao(admin(), -86400)))).isEqualTo(401);
	}

	@Test
	void ca04_6_token_sem_exp_ou_sem_sub_401() {
		// port: test_ca41_12_token_sem_exp_ou_sem_sub_401
		var semExp = admin();
		semExp.remove("exp");
		assertThat(status(renovar(assinar(semExp)))).isEqualTo(401);
		var semSub = admin();
		semSub.remove("sub");
		assertThat(status(renovar(assinar(semSub)))).isEqualTo(401);
	}

	@Test
	void ca04_6_assinatura_errada_e_alg_none_401() {
		// port: test_ca41_12_assinatura_errada_e_alg_none_401
		String errada = assinar(CABECALHO, paraJson(admin()), "outro-segredo-qualquer-com-mais-de-32-caracteres");
		assertThat(status(renovar(errada))).isEqualTo(401);
		var b64 = java.util.Base64.getUrlEncoder().withoutPadding();
		String none = b64.encodeToString("{\"alg\":\"none\",\"typ\":\"JWT\"}".getBytes()) + "."
				+ b64.encodeToString(paraJson(admin()).getBytes()) + ".";
		assertThat(status(renovar(none))).isEqualTo(401);
	}

	@Test
	void ca04_6_conta_inativa_401() {
		// port: test_ca41_12_conta_inativa_401
		long id = criarUsuario("inativo", Map.of(), 1, 0, 0);
		assertThat(status(renovar(tokenDoUsuarioComIat(id, 1)))).isEqualTo(401);
	}

	@Test
	void ca04_6_conta_que_ficou_inativa_depois_de_ter_token_401() {
		// port: test_ca41_12_conta_que_ficou_inativa_depois_de_ter_token_401
		long id = criarUsuario("saiu", Map.of());
		String token = tokenDoUsuarioComIat(id, 1);
		assertThat(status(renovar(token))).isEqualTo(200);
		jdbc.sql("UPDATE painel_usuario SET ativo = 0 WHERE id = ?").param(id).update();
		assertThat(status(renovar(token))).isEqualTo(401);
	}

	@Test
	void ca04_6_versao_de_sessao_trocada_401_inclusive_para_o_token_renovado() {
		// port: test_ca41_12_versao_de_sessao_trocada_401; test_ca41_12_o_token_renovado_tambem_cai_quando_a_versao_muda
		long id = criarUsuario("trocou", Map.of());
		String token = tokenDoUsuarioComIat(id, 1);
		String novo = corpo(renovar(token)).get("token").asString();
		jdbc.sql("UPDATE painel_usuario SET versao_sessao = versao_sessao + 1 WHERE id = ?").param(id).update();
		assertThat(status(renovar(token))).isEqualTo(401);
		assertThat(status(renovar(novo))).isEqualTo(401);
		assertThat(status(obter("/api/eu", novo))).isEqualTo(401);
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = { "\"1\"", "true", "1.0" })
	void ca04_6_usuario_com_v_ausente_ou_de_tipo_errado_401(String v) {
		// port: test_ca41_12_usuario_com_v_ausente_ou_de_tipo_errado_401
		long id = criarUsuario("tipo", Map.of());
		long agora = agoraEpoch();
		String vJson = v == null ? "" : ",\"v\":" + v;
		String payload = "{\"sub\":\"u:" + id + "\"" + vJson + ",\"iat\":" + agora + ",\"exp\":" + (agora + 3600) + "}";
		assertThat(status(renovar(assinar(CABECALHO, payload, SEGREDO)))).isEqualTo(401);
	}

	@Test
	void ca04_6_usuario_inexistente_ou_sub_estranho_401() {
		// port: test_ca41_12_usuario_inexistente_ou_sub_estranho_401
		for (String sub : new String[] { "u:999999", "u:abc", "u:-1", "root", "admin ", "ADMIN" }) {
			assertThat(status(renovar(assinarMapa(padrao(sub, 1L))))).as(sub).isEqualTo(401);
		}
	}

	@Test
	void ca04_6_metodo_get_nao_renova() {
		// port: test_ca41_12_metodo_get_nao_renova
		assertThat(status(obter(URL, tokenDoDonoComIat()))).isEqualTo(405);
	}

	// --- o teto de 7 dias ---

	@Test
	void ca04_6_depois_do_teto_desde_o_login_401() {
		// port: test_ca41_12_depois_do_teto_desde_o_login_401
		assertThat(status(renovar(tokenComLogin(agoraEpoch() - SETE_DIAS - 60)))).isEqualTo(401);
	}

	@Test
	void ca04_6_um_pouco_antes_do_teto_renova_e_o_exp_nao_passa_do_teto() {
		// port: test_ca41_12_um_pouco_antes_do_teto_renova_e_o_exp_nao_passa_do_teto
		long login = agoraEpoch() - (SETE_DIAS - 3600);
		var r = renovar(tokenComLogin(login));
		assertThat(status(r)).isEqualTo(200);
		var novo = claims(corpo(r).get("token").asString());
		assertThat(novo.get("login").asLong()).isEqualTo(login);
		assertThat(novo.get("exp").asLong()).isEqualTo(login + SETE_DIAS).isEqualTo(agoraEpoch() + 3600);
		assertThat(corpo(r).get("expira_em").asString())
			.isEqualTo(DateTimeFormatter.ISO_INSTANT.format(Instant.ofEpochSecond(login + SETE_DIAS)));
	}

	@Test
	void ca04_6_sessao_inteira_morre_no_teto_mesmo_sem_renovar() {
		// port: test_ca41_12_sessao_inteira_morre_no_teto_mesmo_sem_renovar
		long login = agoraEpoch() - (SETE_DIAS - 300);
		String novo = corpo(renovar(tokenComLogin(login))).get("token").asString();
		assertThat(claims(novo).get("exp").asLong() - login).isLessThanOrEqualTo(SETE_DIAS);
		relogio.avancar(Duration.ofMinutes(6));
		assertThat(status(obter("/api/eu", novo))).isEqualTo(401);
	}

	@Test
	void ca04_6_token_sem_login_usa_o_iat() {
		// port: test_ca41_12_token_sem_login_usa_o_iat
		var velho = admin();
		velho.put("iat", agoraEpoch() - SETE_DIAS - 3600);
		assertThat(status(renovar(assinar(velho)))).isEqualTo(401);
		var ok = admin();
		long iat = agoraEpoch() - 3 * 86400L;
		ok.put("iat", iat);
		var r = renovar(assinar(ok));
		assertThat(status(r)).isEqualTo(200);
		assertThat(claims(corpo(r).get("token").asString()).get("login").asLong()).isEqualTo(iat);
	}

	@Test
	void ca04_6_token_sem_login_e_sem_iat_401() {
		// port: test_ca41_12_token_sem_login_e_sem_iat_401
		var m = admin();
		m.remove("iat");
		assertThat(status(renovar(assinar(m)))).isEqualTo(401);
	}

	@ParameterizedTest
	@ValueSource(strings = { "\"ontem\"", "true", "null", "[1]", "{\"a\":1}" })
	void ca04_6_login_de_tipo_errado_cai_no_iat(String login) {
		// port: test_ca41_12_login_de_tipo_errado_cai_no_iat
		long iat = agoraEpoch() - 100;
		String payload = "{\"sub\":\"admin\",\"iat\":" + iat + ",\"exp\":" + (agoraEpoch() + 3600) + ",\"login\":" + login
				+ "}";
		var r = renovar(assinar(CABECALHO, payload, SEGREDO));
		assertThat(status(r)).isEqualTo(200);
		assertThat(claims(corpo(r).get("token").asString()).get("login").asLong()).isEqualTo(iat);
	}

	@Test
	void ca04_6_login_absurdo_nao_vira_500() {
		// port: test_ca41_12_login_absurdo_nao_vira_erro_500
		for (String absurdo : new String[] { BigInteger.TEN.pow(20).toString(), "-" + BigInteger.TEN.pow(20), "1e300",
				"-1e300" }) {
			String payload = "{\"sub\":\"admin\",\"iat\":" + agoraEpoch() + ",\"exp\":" + (agoraEpoch() + 3600)
					+ ",\"login\":" + absurdo + "}";
			int s = status(renovar(assinar(CABECALHO, payload, SEGREDO)));
			assertThat(s).as(absurdo).isIn(200, 401);
		}
	}

	@Test
	void ca04_6_login_no_futuro_da_401() {
		// port: test_ca41_12_login_no_futuro_nao_estende_o_teto (o Python dá 401 acima de 5 min de folga)
		assertThat(status(renovar(tokenComLogin(agoraEpoch() + 365 * 86400L)))).isEqualTo(401);
		assertThat(status(renovar(tokenComLogin(agoraEpoch() + 6 * 60)))).isEqualTo(401);
		var folga = renovar(tokenComLogin(agoraEpoch() + 4 * 60));
		assertThat(status(folga)).isEqualTo(200);
		assertThat(claims(corpo(folga).get("token").asString()).get("exp").asLong()).isEqualTo(agoraEpoch() + 12 * 3600);
	}

	// --- várias renovações ---

	@Test
	void ca04_6_varias_renovacoes_mantem_login_sub_e_versao() {
		// port: test_ca41_12_varias_renovacoes_mantem_login_sub_e_versao
		long id = criarUsuario("serie", Map.of(), 4, 1, 0);
		String token = tokenDoUsuarioComIat(id, 4);
		long iatOriginal = claims(token).get("iat").asLong();
		for (int i = 0; i < 6; i++) {
			var r = renovar(token);
			assertThat(status(r)).isEqualTo(200);
			token = corpo(r).get("token").asString();
			JsonNode c = claims(token);
			assertThat(c.get("sub").asString()).isEqualTo("u:" + id);
			assertThat(c.get("v").asLong()).isEqualTo(4);
			assertThat(c.get("login").asLong()).isEqualTo(iatOriginal);
			relogio.avancar(Duration.ofHours(1));
		}
		assertThat(status(obter("/api/eu", token))).isEqualTo(200);
	}

	@Test
	void ca04_6_serie_de_renovacoes_nao_ultrapassa_o_teto() {
		// port: test_ca41_12_serie_de_renovacoes_nao_ultrapassa_o_teto: o relógio anda, o login fica
		long login = agoraEpoch() - (SETE_DIAS - 30);
		String token = tokenComLogin(login);
		int ultimo = 200;
		for (int i = 0; i < 5 && ultimo == 200; i++) {
			var r = renovar(token);
			ultimo = status(r);
			if (ultimo == 200) {
				token = corpo(r).get("token").asString();
				assertThat(claims(token).get("login").asLong()).isEqualTo(login);
				assertThat(claims(token).get("exp").asLong()).isLessThanOrEqualTo(login + SETE_DIAS);
			}
			relogio.avancar(Duration.ofSeconds(10));
		}
		assertThat(ultimo).isIn(200, 401);
		relogio.avancar(Duration.ofMinutes(1));
		assertThat(status(renovar(token))).isEqualTo(401);
	}

	@Test
	void ca04_6_renovar_e_idempotente_em_efeito_no_banco() {
		// port: test_ca41_12_renovar_e_idempotente_em_efeito_no_banco
		long id = criarUsuario("idem", Map.of());
		var antes = linhaDoUsuario(id);
		String token = tokenDoUsuarioComIat(id, 1);
		for (int i = 0; i < 3; i++) {
			assertThat(status(renovar(token))).isEqualTo(200);
		}
		assertThat(linhaDoUsuario(id)).isEqualTo(antes);
	}

	// --- auditoria ---

	@Test
	void ca04_6_renovar_nao_entra_na_auditoria() {
		// port: test_ca41_12_renovar_nao_entra_na_auditoria
		long id = criarUsuario("auditado", Map.of());
		assertThat(status(renovar(tokenDoUsuarioComIat(id, 1)))).isEqualTo(200);
		assertThat(status(renovar(tokenDoDonoComIat()))).isEqualTo(200);
		assertThat(status(renovar("lixo"))).isEqualTo(401);
		assertThat(contar("SELECT count(*) FROM painel_auditoria")).isZero();
	}

	@Test
	void ca04_6_outra_escrita_continua_auditada() {
		// port: test_ca41_12_outra_escrita_continua_auditada (controle: a exceção é só da rota de renovar)
		var r = json("POST", "/api/usuarios", tokenDoDonoComIat(), mapa("login", "controle", "nome", "C"));
		assertThat(status(r)).isEqualTo(201);
		assertThat(contar("SELECT count(*) FROM painel_auditoria")).isEqualTo(1);
	}
}
