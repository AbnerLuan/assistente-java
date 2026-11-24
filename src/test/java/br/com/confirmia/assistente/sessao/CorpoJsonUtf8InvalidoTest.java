package br.com.confirmia.assistente.sessao;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.test.web.servlet.MvcResult;

/** CA04.13 (D7): corpo JSON com bytes que não são UTF-8 válido dá 400 "There was an error parsing the body". */
class CorpoJsonUtf8InvalidoTest extends BaseDeSessao {

	private static byte[] corpo(int... bytes) {
		var out = new ByteArrayOutputStream();
		out.writeBytes("{\"senha\": \"a".getBytes(StandardCharsets.UTF_8));
		for (int b : bytes) {
			out.write(b);
		}
		out.writeBytes("b\"}".getBytes(StandardCharsets.UTF_8));
		return out.toByteArray();
	}

	static java.util.stream.Stream<byte[]> invalidos() {
		return java.util.stream.Stream.of(corpo(0xFF), corpo(0xC3), corpo(0xC0, 0x80),
				corpo(0xF5, 0x80, 0x80, 0x80), corpo(0xE2, 0x82), corpo(0x80));
	}

	private static final String ERRO = "{\"detail\":\"There was an error parsing the body\"}";

	@org.junit.jupiter.api.Test
	void ca04_13_surrogate_codificado_nao_e_400_o_python_decodifica_com_surrogatepass() {
		// json.loads(bytes) do Python 3.13 aceita ED A0 80 (um surrogate codificado): o login segue e a senha não confere
		byte[] bytes = {'{', '"', 's', 'e', 'n', 'h', 'a', '"', ':', '"', 'a', (byte) 0xED, (byte) 0xA0, (byte) 0x80, 'b', '"',
				'}'};
		var r = enviar("POST", "/api/auth/login", null, bytes, "application/json", null);
		assertThat(status(r)).isEqualTo(401);
	}

	@ParameterizedTest
	@MethodSource("invalidos")
	void ca04_13_login_com_utf8_invalido_da_400(byte[] bytes) {
		var r = enviar("POST", "/api/auth/login", null, bytes, "application/json", null);
		assertThat(status(r)).isEqualTo(400);
		assertThat(texto(r)).isEqualTo(ERRO);
	}

	@Test
	void ca04_13_vale_para_json_de_charset_utf8_e_para_o_sufixo_mais_json() {
		for (String tipo : new String[]{"application/json; charset=utf-8", "application/problem+json"}) {
			var r = enviar("POST", "/api/auth/login", null, corpo(0xFF), tipo, null);
			assertThat(status(r)).as(tipo).isEqualTo(400);
			assertThat(texto(r)).isEqualTo(ERRO);
		}
	}

	@Test
	void ca04_13_sem_content_type_json_nao_e_decodificado_e_da_422() {
		var r = enviar("POST", "/api/auth/login", null, corpo(0xFF), "text/plain", null);
		assertThat(status(r)).isEqualTo(422);
	}

	@Test
	void ca04_13_utf8_valido_nao_dispara_o_400() {
		var r = enviar("POST", "/api/auth/login", null, "{\"senha\": \"aé😀b\"}".getBytes(StandardCharsets.UTF_8),
				"application/json", null);
		assertThat(status(r)).isEqualTo(401);
	}

	@Test
	void ca04_13_so_com_token_valido_em_toda_rota_com_corpo_json_e_401_sem_ele() {
		long id = criarUsuario("alvo", Map.of());
		String[][] rotas = {{"POST", "/api/auth/senha"}, {"POST", "/api/usuarios"}, {"PUT", "/api/usuarios/" + id},
				{"POST", "/api/numeros"}, {"PATCH", "/api/numeros/1"}};
		for (String[] rota : rotas) {
			for (String token : new String[]{null, "lixo", tokenDoDono()}) {
				MvcResult r = enviar(rota[0], rota[1], token, corpo(0xFF), "application/json", null);
				// FI-1, regra 4: o token vem antes do corpo
				boolean semToken = token == null || token.equals("lixo");
				assertThat(status(r)).as(rota[0] + " " + rota[1] + " token=" + (token == null ? "nenhum" : "x"))
						.isEqualTo(semToken ? 401 : 400);
				if (!semToken) {
					assertThat(texto(r)).isEqualTo(ERRO);
				}
			}
		}
	}

	@Test
	void ca04_13_usuario_sem_permissao_recebe_o_403_e_nao_o_400() {
		long id = criarUsuario("alvo", Map.of());
		// FI-1, regra 4: a permissão vem antes do corpo
		var r = enviar("POST", "/api/usuarios", tokenDoUsuarioComIat(id, 1), corpo(0xFF), "application/json", null);
		assertThat(status(r)).isEqualTo(403);
	}

	@Test
	void ca04_13_com_token_valido_o_400_vira_linha_de_auditoria_e_sem_token_nao() {
		// o 400 sai do HTTPException ao ler o corpo, como o 422 de json_invalid: a auditoria usa o token (quem_pelo_token)
		enviar("POST", "/api/usuarios", null, corpo(0xFF), "application/json", null);
		enviar("POST", "/api/usuarios", "lixo", corpo(0xFF), "application/json", null);
		assertThat(auditoriaTodas()).isEmpty();
		enviar("POST", "/api/usuarios", tokenDoDono(), corpo(0xFF), "application/json", null);
		var l = auditoriaTodas();
		assertThat(l).hasSize(1);
		assertThat(l.get(0).get("status")).isEqualTo(400L);
		assertThat(l.get(0).get("rota")).isEqualTo("/api/usuarios");
	}

	@Test
	void ca04_13_nada_e_gravado_quando_o_corpo_e_invalido() {
		var r = enviar("POST", "/api/usuarios", tokenDoDono(), corpo(0xFF), "application/json", null);
		assertThat(status(r)).isEqualTo(400);
		assertThat(contar("SELECT count(*) FROM painel_usuario")).isZero();
	}
}
