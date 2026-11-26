package br.com.confirmia.assistente.sessao;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import br.com.confirmia.assistente.base.teste.RelogioDeTeste;

/** CA09.3 (troca), CA09.4 (uso único em série) e CA09.7 (sessão não é passe, passe não é sessão). */
class PasseTrocaTest extends PasseBase {

	@Test
	void ca09_3_trocar_devolve_sessao_que_funciona_no_status() {
		// port: test_spec09_passe.py::test_ca09_3_trocar_devolve_sessao_que_funciona_no_status
		String p = passe();
		var r = trocar(p);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(chaves(corpo(r))).containsExactly("token", "expira_em");
		assertThat(r.getResponse().getHeader("Cache-Control")).isEqualTo("no-store");
		String token = tokenDe(r);
		assertThat(assinaturaConfere(token, SEGREDO)).isTrue();
		var claims = claims(token);
		// F4a (D7): o passe continua com sub admin, mas a sessão que sai dele é a do membro dono desta instalação
		assertThat(claims.get("sub").asString()).isEqualTo("e:1");
		assertThat(claims.get("v").asLong()).isEqualTo(1);
		assertThat(claims.get("exp").asLong() - claims.get("iat").asLong()).isEqualTo(12 * 3600);
		assertThat(claims.has("jti")).isFalse();
		assertThat(claims.has("aud")).isFalse();
		assertThat(claims.has("iss")).isFalse();
		assertThat(Instant.parse(corpo(r).get("expira_em").asString()).getEpochSecond())
				.isEqualTo(claims.get("exp").asLong());
		var s = obter("/api/status", token);
		assertThat(status(s)).isEqualTo(200);
		assertThat(corpo(s).get("perfil").asString()).isEqualTo("PESSOAL");
		assertThat(corpo(s).get("outro_painel").asBoolean()).isTrue();
		String jti = claimsDoPasse(p).get("jti").asString();
		assertThat(jtiUsados()).containsExactly(jti);
		var usadoEm = jdbc.sql("SELECT usado_em FROM painel_passe_usado WHERE jti = ?").param(jti).query(String.class)
				.single();
		assertThat(usadoEm).isEqualTo(LocalDateTime.now(relogio).format(DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss")));
		assertThat(RelogioDeTeste.ZONA).isEqualTo(relogio.getZone());
	}

	@Test
	void ca09_3_trocar_nao_exige_bearer_e_ignora_bearer_invalido() {
		// port: test_spec09_passe.py::test_ca09_3_trocar_nao_exige_bearer_e_ignora_bearer_invalido
		var r = chamar(MockMvcRequestBuilders.post(URL_TROCAR).header("Authorization", "Bearer lixo")
				.contentType("application/json")
				.content(paraJson(mapa("passe", passe()))));
		aceito(r);
	}

	@Test
	void ca09_3_campo_extra_no_corpo_e_ignorado() {
		// port: test_spec09_passe.py::test_ca09_5_campo_extra_no_corpo_nao_atrapalha
		aceito(chamar(MockMvcRequestBuilders.post(URL_TROCAR).contentType("application/json")
				.content(paraJson(mapa("passe", passe(), "senha", "x", "admin", true)))));
	}

	@ParameterizedTest
	@ValueSource(strings = {"application/json", "text/plain", "application/x-www-form-urlencoded", "NENHUM"})
	void ca09_3_content_type_e_ignorado_o_corpo_e_sempre_json(String tipo) {
		byte[] corpo = paraJson(mapa("passe", passe())).getBytes(StandardCharsets.UTF_8);
		var r = trocarCru(corpo, tipo.equals("NENHUM") ? null : tipo, null, null);
		aceito(r);
		assertThat(jtiUsados()).hasSize(1);
	}

	@Test
	void ca09_3_formulario_de_verdade_nao_vira_parametro() {
		// o corpo de formulário "passe=..." não é JSON: 422, e o passe segue sem gasto
		String p = passe();
		var r = trocarCru(("passe=" + p).getBytes(StandardCharsets.UTF_8), "application/x-www-form-urlencoded", null,
				ip(5));
		assertThat(status(r)).isEqualTo(422);
		assertThat(texto(r)).doesNotContain(p);
		assertThat(jtiUsados()).isEmpty();
		aceito(trocar(p));
	}

	// --- CA09.4 em série ---

	@Test
	void ca09_4_mesmo_passe_duas_vezes() {
		// port: test_spec09_passe.py::test_ca09_4_mesmo_passe_duas_vezes
		String p = passe();
		aceito(trocar(p));
		recusado(trocar(p));
		recusado(trocar(p));
		assertThat(jtiUsados()).hasSize(1);
	}

	@Test
	void ca09_4_passe_emitido_pela_rota_so_vale_uma_vez() {
		// port: test_spec09_passe.py::test_ca09_4_passe_emitido_pela_rota_so_vale_uma_vez
		// emitido aqui (PESSOAL, aud ATENDIMENTO); o destino de verdade é outro contexto (PasseDoisPaineisTest).
		// Aqui o passe volta ao próprio PESSOAL pelo mesmo jti: recusado, e o jti não é gasto.
		String p = pedirPasse();
		recusado(trocar(p));
		assertThat(jtiUsados()).isEmpty();
		// o mesmo jti com as claims invertidas (como se viesse do ATENDIMENTO) vale uma vez só
		var claims = claimsDoPasse(p);
		var invertido = claimsValidas();
		invertido.put("jti", claims.get("jti").asString());
		String vindoDeLa = registrar(hs256(invertido, MASTER));
		aceito(trocar(vindoDeLa));
		recusado(trocar(vindoDeLa));
	}

	@Test
	void ca09_4_passe_recusado_nao_queima_o_jti() {
		// port: test_spec09_passe.py::test_ca09_4_passe_recusado_nao_queima_o_jti
		String jti = "MesmoJtiParaOsDois12";
		recusado(trocar(passe(Map.of("jti", jti, "aud", "ATENDIMENTO")), ip(1)));
		recusado(trocar(passe(Map.of("jti", jti, "iat", agoraEpoch() - 120, "exp", agoraEpoch() - 60)), ip(2)));
		recusado(trocar(passeCom("x".repeat(40), Map.of("jti", jti)), ip(3)));
		assertThat(jtiUsados()).isEmpty();
		aceito(trocar(passe(Map.of("jti", jti)), ip(4)));
		assertThat(jtiUsados()).containsExactly(jti);
	}

	@Test
	void ca09_4_cinco_passes_diferentes_em_sequencia_passam_todos() {
		for (int i = 0; i < 5; i++) {
			aceito(trocar(passe()));
		}
		assertThat(jtiUsados()).hasSize(5);
	}

	@Test
	void ca09_4_passe_gasto_no_python_vale_como_gasto_no_java() {
		// o mesmo banco: um jti já gravado (por outro processo) é "já usado"
		String jti = "JtiGastoPeloPython001";
		jdbc.sql("INSERT INTO painel_passe_usado (jti, usado_em) VALUES (?, ?)")
				.params(jti, LocalDateTime.now(relogio).format(DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss")))
				.update();
		recusado(trocar(passe(Map.of("jti", jti))));
		assertThat(jtiUsados()).containsExactly(jti);
	}

	// --- CA09.7 ---

	@Test
	void ca09_7_sessoes_e_tokens_como_passe_dao_401() {
		// port: test_spec09_passe.py::test_ca09_5_bearer_de_sessao_como_passe_401
		recusado(trocar(registrar(tokenDoDono()), ip(1)));
		recusado(trocar(registrar(hs256(mapa("sub", "admin", "iat", agoraEpoch(), "exp", agoraEpoch() + 3600),
				JWT_ATENDIMENTO)), ip(2)));
		var login = entrarComoDono(adminPassword, ip(3));
		recusado(trocar(registrar(tokenDe(login)), ip(4)));
		String sessao = tokenDe(trocar(passe()));
		recusado(trocar(registrar(sessao), ip(5)));
	}

	@Test
	void ca09_7_passe_com_claims_certas_assinado_com_o_jwt_secret_da_401() {
		// port: test_spec09_passe.py::test_ca09_5_sessao_com_claims_de_passe_assinada_com_jwt_secret_401
		recusado(trocar(passeCom(SEGREDO, Map.of())));
		// port: test_spec09_passe.py::test_ca09_5_passe_com_sub_admin_e_exp_assinado_com_jwt_secret_e_aceito_so_como_bearer
		recusado(trocar(passeCom(SEGREDO, Map.of("exp", agoraEpoch() + 60)), ip(2)));
		assertThat(jtiUsados()).isEmpty();
	}

	@Test
	void ca09_7_passe_valido_como_bearer_da_401_e_nao_gasta_o_jti() {
		// port: test_spec09_passe.py::test_ca09_5_passe_como_bearer_401
		String p = passe();
		for (String[] rota : new String[][]{{"GET", "/api/status"}, {"POST", URL_PASSE}, {"GET", "/api/agentes"},
				{"GET", "/api/conversas"}}) {
			assertThat(status(enviar(rota[0], rota[1], p, null, null, null))).as(rota[1]).isEqualTo(401);
		}
		String q = pedirPasse();
		assertThat(status(obter("/api/status", q))).isEqualTo(401);
		assertThat(jtiUsados()).isEmpty();
		aceito(trocar(p));
	}

	@Test
	void ca09_7_token_de_usuario_assinado_com_o_segredo_mestre_da_401() {
		long id = criarUsuario("ana.teste", Map.of("numeros", "ver"), 1, 1, 0);
		for (String url : List.of("/api/numeros", "/api/eu")) {
			var forjado = hs256(mapa("sub", "u:" + id, "v", 1, "iat", agoraEpoch(), "exp", agoraEpoch() + 3600), MASTER);
			assertThat(status(obter(url, forjado))).as(url).isEqualTo(401);
			var admin = hs256(mapa("sub", "admin", "iat", agoraEpoch(), "exp", agoraEpoch() + 3600), MASTER);
			assertThat(status(obter(url, admin))).as(url).isEqualTo(401);
		}
	}
}
