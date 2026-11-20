package br.com.confirmia.assistente.sessao;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/** CA09.1 (emissão) e CA09.2 (emissão recusada) no PESSOAL, com o recurso ligado. */
class PasseEmissaoTest extends PasseBase {

	@Test
	void ca09_1_passe_tem_url_e_claims_certas() {
		// port: test_spec09_passe.py::test_ca09_1_passe_tem_url_e_claims_certas
		var r = emitirComo(tokenDoDono());
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(chaves(corpo(r))).containsExactly("url");
		assertThat(r.getResponse().getHeader("Cache-Control")).isEqualTo("no-store");
		String url = corpo(r).get("url").asString();
		String prefixo = URL_ATENDIMENTO + "/admin/entrar#passe=";
		assertThat(url).startsWith(prefixo);
		String p = registrar(url.substring(prefixo.length()));
		URI uri = URI.create(url);
		assertThat(uri.getRawQuery()).isNull();
		assertThat(uri.getPath()).isEqualTo("/admin/entrar");
		String[] partes = p.split("\\.", -1);
		assertThat(partes).hasSize(3);
		// o cabeçalho do PyJWT: chaves ordenadas, sem espaços
		assertThat(partes[0]).isEqualTo(CABECALHO_PYJWT);
		String payload = new String(Base64.getUrlDecoder().decode(partes[1]), StandardCharsets.UTF_8);
		// ordem das claims e separadores compactos, como o json.dumps(separators=(",", ":")) do PyJWT
		assertThat(payload).matches("\\{\"sub\":\"admin\",\"iss\":\"PESSOAL\",\"aud\":\"ATENDIMENTO\",\"iat\":[0-9]+,"
				+ "\"exp\":[0-9]+,\"jti\":\"[A-Za-z0-9_-]{22}\"\\}");
		assertThat(p).doesNotContain("=").doesNotContain("+").doesNotContain("/");
		var claims = claimsDoPasse(p);
		assertThat(claims.get("iat").asLong()).isEqualTo(agoraEpoch());
		assertThat(claims.get("exp").asLong() - claims.get("iat").asLong()).isEqualTo(60);
		assertThat(Base64.getUrlDecoder().decode(claims.get("jti").asString())).hasSize(16);
		assertThat(assinaturaConfere(p, MASTER)).isTrue();
		assertThat(assinaturaConfere(p, SEGREDO)).isFalse();
		assertThat(assinaturaConfere(p, JWT_ATENDIMENTO)).isFalse();
		assertThat(texto(r)).doesNotContain(MASTER);
	}

	@Test
	void ca09_1_cada_passe_tem_jti_proprio() {
		// port: test_spec09_passe.py::test_ca09_1_cada_passe_tem_jti_proprio
		var jtis = new HashSet<String>();
		for (int i = 0; i < 20; i++) {
			jtis.add(claimsDoPasse(pedirPasse()).get("jti").asString());
		}
		assertThat(jtis).hasSize(20);
		assertThat(jtiUsados()).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(strings = { "https://atendimento.exemplo.invalid/", "https://atendimento.exemplo.invalid///" })
	void ca09_1_url_com_barra_no_fim_nao_duplica(String url) {
		// port: test_spec09_passe.py::test_ca09_1_url_com_barra_no_fim_nao_duplica
		configurar(MASTER, url);
		var r = emitirComo(tokenDoDono());
		assertThat(status(r)).isEqualTo(200);
		assertThat(corpo(r).get("url").asString()).startsWith("https://atendimento.exemplo.invalid/admin/entrar#passe=");
		registrar(corpo(r).get("url").asString().split("#passe=", 2)[1]);
	}

	@Test
	void ca09_1_url_e_segredo_com_espaco_em_volta_valem_depois_do_strip() {
		configurar("  " + MASTER + "\n", "  " + URL_ATENDIMENTO + "/  ");
		var r = emitirComo(tokenDoDono());
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		String url = corpo(r).get("url").asString();
		assertThat(url).startsWith(URL_ATENDIMENTO + "/admin/entrar#passe=");
		assertThat(assinaturaConfere(registrar(url.split("#passe=", 2)[1]), MASTER)).isTrue();
	}

	@Test
	void ca09_1_segredo_com_acento_assina_com_a_chave_em_utf8() {
		String acento = "ç".repeat(16);
		configurar(acento, URL_ATENDIMENTO);
		var r = emitirComo(tokenDoDono());
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		String p = registrar(corpo(r).get("url").asString().split("#passe=", 2)[1]);
		assertThat(assinaturaConfere(p, acento)).isTrue();
	}

	@Test
	void ca09_1_get_nao_emite_passe() {
		// port: test_spec09_passe.py::test_ca09_1_get_nao_emite_passe
		var r = enviar("GET", URL_PASSE, tokenDoDono(), null, null, null);
		assertThat(status(r)).isEqualTo(405);
		assertThat(corpo(r).toString()).isEqualTo("{\"detail\":\"Method Not Allowed\"}");
		assertThat(r.getResponse().getHeader("Allow")).isEqualTo("POST");
		assertThat(jtiUsados()).isEmpty();
	}

	// --- CA09.2 ---

	private String cabecalhoDe(String caso) {
		long agora = agoraEpoch();
		return switch (caso) {
			case "sem" -> null;
			case "vazio" -> "";
			case "bearer-sem-token" -> "Bearer";
			case "bearer-espacos" -> "Bearer    ";
			case "basic" -> "Basic YWRtaW46c2VuaGE=";
			case "vencido" -> bearer(hs256(mapa("sub", "admin", "iat", agora - 10, "exp", agora - 1), SEGREDO));
			case "segredo-errado" -> bearer(hs256(mapa("sub", "admin", "iat", agora, "exp", agora + 3600),
					"outro-segredo-qualquer-com-mais-de-32-bytes"));
			case "assinado-com-master" -> bearer(hs256(mapa("sub", "admin", "iat", agora, "exp", agora + 3600), MASTER));
			case "sub-colaborador" -> bearer(hs256(mapa("sub", "colaborador", "iat", agora, "exp", agora + 3600), SEGREDO));
			case "sem-sub" -> bearer(hs256(mapa("iat", agora, "exp", agora + 3600), SEGREDO));
			case "sem-exp" -> bearer(hs256(mapa("sub", "admin", "iat", agora), SEGREDO));
			case "hs512" -> bearer(montar("{\"alg\":\"HS512\",\"typ\":\"JWT\"}",
					jsonDe(mapa("sub", "admin", "iat", agora, "exp", agora + 3600)), SEGREDO, "HmacSHA512"));
			case "lixo" -> bearer("lixo");
			case "abc" -> bearer("a.b.c");
			case "alg-none" -> bearer(hs256("{\"alg\":\"none\",\"typ\":\"JWT\"}",
					jsonDe(mapa("sub", "admin", "iat", agora, "exp", agora + 3600)), null));
			case "sessao-do-atendimento" -> bearer(hs256(mapa("sub", "admin", "iat", agora, "exp", agora + 3600),
					JWT_ATENDIMENTO));
			default -> throw new IllegalArgumentException(caso);
		};
	}

	@ParameterizedTest
	@ValueSource(strings = { "sem", "vazio", "bearer-sem-token", "bearer-espacos", "basic", "vencido", "segredo-errado",
			"assinado-com-master", "sub-colaborador", "sem-sub", "sem-exp", "hs512", "lixo", "abc", "alg-none",
			"sessao-do-atendimento" })
	void ca09_2_passe_sem_sessao_valida_401(String caso) {
		// port: test_spec09_passe.py::test_ca09_2_passe_sem_sessao_valida_401 (14 cabeçalhos)
		// port: test_spec09_passe.py::test_ca09_2_alg_none_como_bearer_401
		// port: test_spec09_passe.py::test_ca09_2_sessao_do_atendimento_nao_emite_passe_no_pessoal
		var b = MockMvcRequestBuilders.post(URL_PASSE);
		String h = cabecalhoDe(caso);
		if (h != null) {
			b.header("Authorization", h);
		}
		var r = chamar(b);
		assertThat(status(r)).as(texto(r)).isEqualTo(401);
		assertThat(texto(r)).doesNotContain("passe=");
		assertThat(jtiUsados()).isEmpty();
	}

	@Test
	void ca09_2_usuario_do_painel_com_todas_as_permissoes_recebe_403_master() {
		var r = emitirComo(usuarioComTudo("ana.tudo"));
		assertThat(status(r)).isEqualTo(403);
		assertThat(corpo(r).toString()).isEqualTo("{\"detail\":\"master\"}");
		assertThat(texto(r)).doesNotContain("passe=");
	}

	@Test
	void ca09_2_usuario_com_troca_de_senha_pendente_recebe_403_trocar_senha() {
		long id = criarUsuario("ana.troca", Map.of(), 1, 1, 1);
		var r = emitirComo(tokenDoUsuario(id));
		assertThat(status(r)).isEqualTo(403);
		assertThat(corpo(r).toString()).isEqualTo("{\"detail\":\"trocar_senha\"}");
	}

	@Test
	void ca09_2_desligado_o_dono_recebe_404_e_o_usuario_continua_403() {
		desligar();
		var dono = emitirComo(tokenDoDono());
		assertThat(status(dono)).isEqualTo(404);
		assertThat(corpo(dono).toString()).isEqualTo("{\"detail\":\"Not Found\"}");
		var usuario = emitirComo(usuarioComTudo("ana.tudo"));
		assertThat(status(usuario)).isEqualTo(403);
		assertThat(corpo(usuario).toString()).isEqualTo("{\"detail\":\"master\"}");
	}

	@ParameterizedTest
	@ValueSource(strings = { "lixo", "{", "[1,2", "\u0000\u0001", "{\"passe\":" })
	void ca09_2_corpo_lixo_ou_json_invalido_no_emitir_nao_muda_nada(String lixo) {
		var b = MockMvcRequestBuilders.post(URL_PASSE).header("Authorization", bearer(tokenDoDono()))
			.contentType("application/json")
			.content(lixo.getBytes(StandardCharsets.UTF_8));
		MvcResult r = chamar(b);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		registrar(corpo(r).get("url").asString().split("#passe=", 2)[1]);
	}

	@Test
	void ca09_2_corpo_enorme_no_emitir_nao_e_lido_e_nao_muda_a_resposta() {
		var b = MockMvcRequestBuilders.post(URL_PASSE).header("Authorization", bearer(tokenDoDono()))
			.contentType("application/json")
			.content(new byte[3 * 1024 * 1024]);
		MvcResult r = chamar(b);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		registrar(corpo(r).get("url").asString().split("#passe=", 2)[1]);
	}

	@Test
	void ca09_2_nenhuma_resposta_de_recusa_traz_o_segredo() {
		for (String caso : List.of("sem", "lixo", "assinado-com-master", "alg-none")) {
			var b = MockMvcRequestBuilders.post(URL_PASSE);
			if (cabecalhoDe(caso) != null) {
				b.header("Authorization", cabecalhoDe(caso));
			}
			assertThat(texto(chamar(b))).doesNotContain(MASTER);
		}
	}
}
