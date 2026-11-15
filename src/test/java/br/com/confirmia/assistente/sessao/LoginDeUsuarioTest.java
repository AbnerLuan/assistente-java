package br.com.confirmia.assistente.sessao;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** CA04.2 (login de usuário) e CA04.5 (tempo de resposta); portado de test_spec13_usuarios.py. */
class LoginDeUsuarioTest extends BaseDeSessao {

	@Test
	void ca04_2_login_normalizado_caixa_espacos_e_token_com_sub_e_v() {
		// port: test_login_com_maiusculas_e_espacos_e_normalizado
		long id = criarComHash(LOGIN, HASH_PY, 1, 7, 0, Map.of());
		var r = entrar("  ANA.Teste  ", SENHA);
		assertThat(status(r)).isEqualTo(200);
		assertThat(corpo(r).size()).isEqualTo(2);
		var c = claims(tokenDe(r));
		assertThat(c.get("sub").asString()).isEqualTo("u:" + id);
		assertThat(c.get("v").asLong()).isEqualTo(7);
		assertThat(c.get("exp").asLong() - c.get("iat").asLong()).isEqualTo(12 * 3600);
		assertThat(c.get("login").asLong()).isEqualTo(c.get("iat").asLong());
		assertThat(status(obter("/api/eu", tokenDe(r)))).isEqualTo(200);
	}

	@ParameterizedTest
	@ValueSource(strings = { "\u00a0ana.teste\u00a0", "\u0085ana.teste", "\u2003ana.teste\u3000", "\u001fana.teste",
			"\t\nana.teste\r " })
	void ca04_2_espacos_unicode_das_pontas_sao_aparados_como_o_strip_do_python(String usuario) {
		// Python: str.strip() tira NBSP, NEL e os de largura Unicode antes do isascii
		usuarioDoPython(LOGIN);
		assertThat(status(entrar(usuario, SENHA))).isEqualTo(200);
	}

	@Test
	void ca04_2_inexistente_inativo_e_senha_errada_dao_o_mesmo_401() {
		// port: test_ca13_7_mesma_resposta_para_inexistente_inativo_e_senha_errada
		usuarioDoPython("ativo");
		criarComHash("inativo", HASH_PY, 0, 1, 0, Map.of());
		var respostas = new ArrayList<org.springframework.test.web.servlet.MvcResult>();
		respostas.add(entrar("naoexiste", SENHA));
		respostas.add(entrar("inativo", SENHA));
		respostas.add(entrar("ativo", "senha-errada-xx"));
		for (var r : respostas) {
			assertThat(status(r)).isEqualTo(401);
			assertThat(detalhe(r)).isEqualTo(ERRO_LOGIN);
			assertThat(texto(r)).isEqualTo(texto(respostas.get(0)));
			assertThat(cabecalhos(r)).isEqualTo(cabecalhos(respostas.get(0)));
		}
	}

	@Test
	void ca04_2_senha_de_128_chars_confere_e_de_129_nunca() {
		criarComHash("u128", "scrypt$16384$8$1$ycrLzM3Oz9DR0tPU1dbX2A==$oR/WXJOktxBvQHw5yJrLmICuXECZUISVoRs8AT2P0Es=", 1, 1,
				0, Map.of());
		criarComHash("u129", "scrypt$16384$8$1$MzQ1Njc4OTo7PD0+P0BBQg==$9qeK5ItjwYie3oxm0M51LzTbk8JpA1+EltUVCGq+T2A=", 1,
				1, 0, Map.of());
		assertThat(status(entrar("u128", "x".repeat(128)))).isEqualTo(200);
		// o hash é mesmo o de 129 'y': ainda assim, senha acima de 128 nunca confere
		assertThat(status(entrar("u129", "y".repeat(129)))).isEqualTo(401);
	}

	@Test
	void ca04_2_o_limite_de_128_conta_caracteres_e_nao_unidades_utf16() {
		// 127 'x' + emoji = 128 pontos de código (129 unidades UTF-16): o len() do Python deixa passar
		criarComHash("emoji", "scrypt$16384$8$1$R0hJSktMTU5PUFFSU1RVVg==$2iUstVXJYCi1r8jFoVBcbah0D2X5EoBwJKd34TrKAjc=", 1,
				1, 0, Map.of());
		assertThat(status(entrar("emoji", "x".repeat(127) + "😀"))).isEqualTo(200);
	}

	@Test
	void ca04_2_ultimo_login_em_gravado_so_no_sucesso() {
		// port: test_login_atualiza_ultimo_acesso
		long id = usuarioDoPython(LOGIN);
		entrar(LOGIN, "errada-errada");
		assertThat(linhaDoUsuario(id).get("ultimo_login_em")).isNull();
		assertThat(status(entrar(LOGIN, SENHA))).isEqualTo(200);
		assertThat(linhaDoUsuario(id).get("ultimo_login_em")).isEqualTo(agoraLocal());
	}

	@Test
	void ca04_2_inativo_com_senha_certa_nao_grava_ultimo_login() {
		long id = criarComHash(LOGIN, HASH_PY, 0, 1, 0, Map.of());
		assertThat(status(entrar(LOGIN, SENHA))).isEqualTo(401);
		assertThat(linhaDoUsuario(id).get("ultimo_login_em")).isNull();
	}

	@Test
	void ca04_2_trocar_senha_loga_e_o_eu_traz_a_indicacao() {
		criarComHash(LOGIN, HASH_PY, 1, 1, 1, Map.of("numeros", "editar"));
		var r = entrar(LOGIN, SENHA);
		assertThat(status(r)).isEqualTo(200);
		assertThat(corpo(r).size()).isEqualTo(2);
		var eu = obter("/api/eu", tokenDe(r));
		assertThat(status(eu)).isEqualTo(200);
		assertThat(corpo(eu).get("trocar_senha").asBoolean()).isTrue();
		var resto = obter("/api/numeros", tokenDe(r));
		assertThat(status(resto)).isEqualTo(403);
		assertThat(detalhe(resto)).isEqualTo("trocar_senha");
	}

	@Test
	void ca04_2_senha_certa_de_outro_usuario_nao_entra() {
		usuarioDoPython("fulano");
		criarComHash("beltrano", SEM_DADOS, 1, 1, 0, Map.of());
		assertThat(status(entrar("beltrano", SENHA))).isEqualTo(401);
	}

	@ParameterizedTest
	@ValueSource(strings = { "fulânõ", "\u212aelvin", "\\ud800", "ful\\ud800ano", "fulano\\u0000", "😀", "\u202eana.teste",
			"\u200bana.teste", "a/b" })
	void ca04_2_usuario_esquisito_da_401_e_nunca_500(String usuario) {
		// port: test_login_com_usuario_esquisito_da_401_e_nunca_500 (o escape \\u já vai cru no JSON)
		usuarioDoPython(LOGIN);
		String literal = usuario.startsWith("\\") || usuario.contains("\\u") ? usuario
				: paraJson(usuario).substring(1, paraJson(usuario).length() - 1);
		var r = json("POST", "/api/auth/login", null, "{\"usuario\": \"" + literal + "\", \"senha\": \"" + SENHA + "\"}");
		assertThat(status(r)).isEqualTo(401);
		assertThat(detalhe(r)).isEqualTo(ERRO_LOGIN);
	}

	@Test
	void ca04_2_usuario_enorme_e_com_dez_mil_espacos() {
		// port: test_login_com_usuario_esquisito (a*61, f*100000 e 'fulano' + 10000 espaços)
		usuarioDoPython("fulano");
		assertThat(status(entrar("a".repeat(61), SENHA))).isEqualTo(401);
		assertThat(status(entrar("f".repeat(100_000), SENHA))).isEqualTo(401);
		assertThat(status(entrar("fulano" + " ".repeat(10_000), SENHA))).isEqualTo(200);
	}

	@ParameterizedTest
	@ValueSource(strings = { "", "129", "5000", "\\ud800" })
	void ca04_2_senha_vazia_ou_enorme_da_401(String caso) {
		// port: test_login_de_usuario_com_senha_vazia_ou_enorme_da_401
		usuarioDoPython(LOGIN);
		String senha = switch (caso) {
			case "" -> "";
			case "\\ud800" -> "\\ud800";
			default -> "x".repeat(Integer.parseInt(caso));
		};
		var r = json("POST", "/api/auth/login", null,
				"{\"usuario\": \"" + LOGIN + "\", \"senha\": \"" + senha + "\"}");
		assertThat(status(r)).isEqualTo(401);
	}

	@ParameterizedTest
	@ValueSource(strings = { "[]", "\"x\"", "1", "null", "{\"usuario\": 123, \"senha\": \"x\"}",
			"{\"usuario\": [\"a\"], \"senha\": \"x\"}", "{\"usuario\": \"fulano\"}" })
	void ca04_2_corpo_malformado_da_422(String corpo) {
		// port: test_login_com_corpo_malformado_da_422
		assertThat(status(json("POST", "/api/auth/login", null, corpo))).isEqualTo(422);
	}

	@Test
	void ca04_2_hash_do_banco_estragado_nunca_confere_e_nunca_500() {
		for (String ruim : new String[] { "", "x", "scrypt$1", SEM_DADOS.replace("scrypt$16384", "scrypt$3"),
				SEM_DADOS.replace("$8$1$", "$0$1$"), SEM_DADOS.replace("$8$1$", "$17$1$"),
				SEM_DADOS.replace("$8$1$", "$8$5$"), SEM_DADOS.replace("scrypt$16384", "scrypt$131072"),
				HASH_PY.replace("scrypt$", "bcrypt$"), HASH_PY.replace("AQIDBAUGBwgJCgsMDQ4PEA==", "!!!"),
				HASH_PY + "$extra" }) {
			String login = "u" + Math.abs(ruim.hashCode());
			criarComHash(login, ruim, 1, 1, 0, Map.of());
			var r = entrar(login, SENHA, ip(Math.abs(ruim.hashCode()) % 250 + 1));
			assertThat(status(r)).as(ruim).isEqualTo(401);
		}
	}

	@Test
	void ca04_5_login_inexistente_gasta_o_scrypt_do_hash_falso() {
		// A chamada do scrypt não é observável de fora: mede-se a mesma ordem de tempo (medianas, razão folgada;
		// sem o hash_falso o inexistente responderia em ~1 ms contra dezenas de ms da senha errada)
		int n = 8;
		for (int i = 0; i < n + 2; i++) {
			usuarioDoPython("real" + i);
		}
		entrar("real" + n, "errada-errada", ip(200));
		entrar("fantasma-aquecimento", "errada-errada", ip(201));
		var errada = new ArrayList<Long>();
		var inexistente = new ArrayList<Long>();
		for (int i = 0; i < n; i++) {
			long t0 = System.nanoTime();
			assertThat(status(entrar("real" + i, "errada-errada", ip(10 + i)))).isEqualTo(401);
			errada.add(System.nanoTime() - t0);
			t0 = System.nanoTime();
			assertThat(status(entrar("fantasma" + i, "errada-errada", ip(40 + i)))).isEqualTo(401);
			inexistente.add(System.nanoTime() - t0);
		}
		Collections.sort(errada);
		Collections.sort(inexistente);
		long medErrada = errada.get(n / 2);
		long medInexistente = inexistente.get(n / 2);
		assertThat(medInexistente).as("mediana inexistente %d ns contra senha errada %d ns", medInexistente, medErrada)
			.isGreaterThan(medErrada * 4 / 10);
	}
}
