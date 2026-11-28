package br.com.confirmia.assistente.sessao;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.format.DateTimeFormatter;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/** CA04.1: login do dono (usuário {@code dono} e senha; sem {@code usuario} dá 401, spec X); portado de test_painel_api.py e test_volta6.py. */
class LoginDoDonoTest extends BaseDeSessao {

	@Test
	void ca04_1_login_certo_devolve_token_do_membro_dono_e_expira_em() {
		// port: test_login_certo_devolve_token_que_funciona
		var r = entrarComoDono(adminPassword);
		assertThat(status(r)).isEqualTo(200);
		var corpo = corpo(r);
		assertThat(corpo.size()).isEqualTo(2);
		assertThat(corpo.has("token") && corpo.has("expira_em")).isTrue();
		var c = claims(corpo.get("token").asString());
		// F4a (D6): o dono é o membro da equipe; o token é e:<id> com a versão da sessão dele (o formulário e a resposta seguem iguais)
		assertThat(c.get("sub").asString()).isEqualTo("e:1");
		assertThat(c.get("iat").asLong()).isEqualTo(agoraEpoch());
		assertThat(c.get("exp").asLong() - c.get("iat").asLong()).isEqualTo(12 * 3600);
		assertThat(c.get("login").asLong()).isEqualTo(c.get("iat").asLong());
		assertThat(c.get("v").asLong()).isEqualTo(1);
		String esperado = DateTimeFormatter.ISO_INSTANT.format(java.time.Instant.ofEpochSecond(agoraEpoch() + 12 * 3600));
		assertThat(corpo.get("expira_em").asString()).isEqualTo(esperado).endsWith("Z");
		assertThat(status(obter("/api/eu", corpo.get("token").asString()))).isEqualTo(200);
	}

	static java.util.stream.Stream<String> senhasErradas() {
		return java.util.stream.Stream.of("", " ", "errada", "senha-admin-sintetica-dos-testes ",
				" senha-admin-sintetica-dos-testes", "SENHA-ADMIN-SINTETICA-DOS-TESTES", "senha-admin-sintetica-dos-teste",
				"senha-admin-sintetica-dos-testes\u0000", "\u0000", "senha-admin-testé", "🔑".repeat(1000), "مرحبا",
				"a".repeat(500_000));
	}

	@ParameterizedTest(name = "[{index}] senha errada")
	@MethodSource("senhasErradas")
	void ca04_1_senha_errada_401_sem_token(String senha) {
		// port: test_login_senha_errada_401_sem_token
		var r = entrarComoDono(senha);
		assertThat(status(r)).isEqualTo(401);
		assertThat(texto(r)).doesNotContain("token");
		assertThat(detalhe(r)).isEqualTo(ERRO_LOGIN);
	}

	@ParameterizedTest
	@ValueSource(strings = {"", "nao e json", "[]", "null", "123", "\"senha\"", "{}", "{\"senha\": null}",
			"{\"senha\": 123}", "{\"senha\": [\"x\"]}", "{\"senha\": {\"a\": 1}}", "{\"senha\": true}",
			"{\"senh\": \"x\"}", "{", "{\"senha\": \"abc\""})
	void ca04_1_corpo_malformado_422_nunca_500(String corpo) {
		// port: test_login_corpo_malformado_422_nunca_500
		var r = enviar("POST", "/api/auth/login", null, corpo.getBytes(StandardCharsets.UTF_8), "application/json", null);
		assertThat(status(r)).isEqualTo(422);
		assertThat(texto(r)).doesNotContain("\"token\"");
	}

	@Test
	void ca04_1_form_urlencoded_nao_autentica() {
		// port: test_login_form_urlencoded_nao_autentica
		var r = enviar("POST", "/api/auth/login", null, ("senha=" + adminPassword).getBytes(StandardCharsets.UTF_8),
				"application/x-www-form-urlencoded", null);
		assertThat(status(r)).isEqualTo(422);
	}

	@Test
	void ca04_1_json_sem_content_type_json_da_422_como_o_fastapi() {
		var r = enviar("POST", "/api/auth/login", null,
				("{\"senha\": \"" + adminPassword + "\"}").getBytes(StandardCharsets.UTF_8), "text/plain", null);
		assertThat(status(r)).isEqualTo(422);
	}

	@Test
	void ca04_1_get_nao_existe_405() {
		// port: test_login_get_nao_existe
		var r = obter("/api/auth/login", null);
		assertThat(status(r)).isEqualTo(405);
		assertThat(detalhe(r)).isEqualTo("Method Not Allowed");
	}

	@ParameterizedTest
	@ValueSource(strings = {"", "   ", "	"})
	void cax1_usuario_em_branco_da_401_mesmo_com_a_senha_certa_do_dono(String usuario) {
		var r = entrar(usuario, adminPassword);
		assertThat(status(r)).isEqualTo(401);
		assertThat(detalhe(r)).isEqualTo(ERRO_LOGIN);
		assertThat(texto(r)).doesNotContain("token");
	}

	@Test
	void cax1_login_sem_usuario_da_401_igual_a_senha_errada_de_usuario_e_nao_cria_sessao() {
		var semUsuario = entrarSemUsuario(adminPassword);
		var errada = entrar("dono", "errada");
		assertThat(status(semUsuario)).isEqualTo(401).isEqualTo(status(errada));
		assertThat(texto(semUsuario)).isEqualTo(texto(errada));
	}

	@Test
	void cax1_login_sem_usuario_conta_no_bloqueio() {
		for (int i = 0; i < LIMITE; i++) {
			assertThat(status(entrarSemUsuario(adminPassword))).isEqualTo(401);
		}
		assertThat(status(entrarSemUsuario(adminPassword))).isEqualTo(429);
	}

	@Test
	void cax1_usuario_null_da_401() {
		var r = json("POST", "/api/auth/login", null, "{\"usuario\": null, \"senha\": \"" + adminPassword + "\"}");
		assertThat(status(r)).isEqualTo(401);
	}

	@Test
	void ca04_1_senha_do_dono_com_usuario_informado_nunca_entra() {
		// com `usuario` o login é de usuário: a ADMIN_PASSWORD não vale, exista ou não o usuário
		usuarioDoPython(LOGIN);
		for (String usuario : new String[]{LOGIN, "naoexiste"}) {
			var r = entrar(usuario, adminPassword);
			assertThat(status(r)).isEqualTo(401);
			assertThat(detalhe(r)).isEqualTo(ERRO_LOGIN);
		}
	}

	@Test
	void ca04_1_login_nao_exige_token_mas_rotas_sim() {
		// port: test_login_nao_exige_token_mas_rotas_sim
		assertThat(status(obter("/api/eu", null))).isEqualTo(401);
		assertThat(status(obter("/api/usuarios", null))).isEqualTo(401);
		assertThat(status(entrarComoDono(adminPassword))).isEqualTo(200);
	}

	@Test
	void ca04_1_corpo_acima_de_1_mib_da_413_antes_de_qualquer_coisa() {
		// D8: o login tem o teto de 1 MiB (o Python não tem: desvio consciente da spec 02)
		var grande = ("{\"senha\": \"" + "a".repeat(2 * 1024 * 1024) + "\"}").getBytes(StandardCharsets.UTF_8);
		var r = enviar("POST", "/api/auth/login", null, grande, "application/json", null);
		assertThat(status(r)).isEqualTo(413);
		assertThat(detalhe(r)).isEqualTo("Corpo grande demais");
	}

	@ParameterizedTest
	@ValueSource(strings = {"{\"senha\": \"\\ud800\"}", "{\"senha\": \"\\udfff\"}", "{\"senha\": \"\\udc00\\ud800\"}",
			"{\"senha\": \"senha-admin-sintetica-dos-testes\\ud800\"}",
			"{\"senha\": \"\\ud800senha-admin-sintetica-dos-testes\"}", "{\"senha\": \"\\ud83d\"}"})
	void ca04_1_surrogate_solto_e_401_e_conta_como_falha(String corpo) {
		// port: test_login_surrogate_e_401_e_conta_como_falha; test_login_surrogate_solto_nao_da_500
		for (int i = 0; i < LIMITE; i++) {
			var r = json("POST", "/api/auth/login", null, corpo);
			assertThat(status(r)).isEqualTo(401);
			assertThat(texto(r)).doesNotContain("token");
		}
		var r = entrarComoDono(adminPassword);
		assertThat(status(r)).isEqualTo(429);
		assertThat(Integer.parseInt(cabecalho(r, "Retry-After"))).isGreaterThanOrEqualTo(1);
	}

	@Test
	void ca04_1_surrogate_misturado_com_falhas_normais_bloqueia_no_quinto() {
		// port: test_login_surrogate_misturado_com_falhas_normais_bloqueia_no_quinto
		assertThat(status(json("POST", "/api/auth/login", null, "{\"senha\": \"\\ud800\"}"))).isEqualTo(401);
		assertThat(status(entrarComoDono("x"))).isEqualTo(401);
		assertThat(status(json("POST", "/api/auth/login", null, "{\"senha\": \"\\udfff\"}"))).isEqualTo(401);
		assertThat(status(entrarComoDono("y"))).isEqualTo(401);
		assertThat(status(json("POST", "/api/auth/login", null, "{\"senha\": \"\\ud800\\ud800\"}"))).isEqualTo(401);
		assertThat(status(json("POST", "/api/auth/login", null, "{\"senha\": \"\\ud800\"}"))).isEqualTo(429);
	}

	@Test
	void ca04_1_login_do_dono_nao_grava_ultimo_login_de_ninguem_nem_auditoria() {
		usuarioDoPython(LOGIN);
		assertThat(status(entrarComoDono(adminPassword))).isEqualTo(200);
		assertThat(contar("SELECT count(*) FROM painel_usuario WHERE ultimo_login_em IS NOT NULL")).isZero();
		assertThat(contar("SELECT count(*) FROM painel_auditoria")).isZero();
	}
}
