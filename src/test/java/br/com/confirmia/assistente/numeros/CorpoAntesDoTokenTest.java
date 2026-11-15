package br.com.confirmia.assistente.numeros;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/**
 * CA02.17 (D10): como o FastAPI, o corpo de POST/PATCH dos Números é lido antes das dependências (token e permissão).
 * fastapi/routing.py:430-470 lê o corpo e levanta o 422 json_invalid antes de solve_dependencies (routing.py:482);
 * dentro dela as dependências rodam antes da validação do modelo (dependencies/utils.py:619-681 contra 698-708).
 * Com strict_content_type, só application/json e *+json viram JSON; senão o corpo vai como bytes e a validação do
 * modelo dá model_attributes_type em ["body"] (depois do token). Auditoria: main.py:190-216 e rotas.py:169-208.
 */
class CorpoAntesDoTokenTest extends NumerosComEvolution {

	private static final String VALIDO = "{\"instancia\":\"nova-1\",\"apelido\":\"Novo\"}";
	private static final String MSG_BYTES = "Input should be a valid dictionary or object to extract fields from";

	private MvcResult enviarComTipo(String metodo, String url, String token, String corpo, String contentType) {
		var b = MockMvcRequestBuilders.request(HttpMethod.valueOf(metodo), url);
		if (token != null) {
			b.header("Authorization", "Bearer " + token);
		}
		if (contentType != null) {
			b.contentType(contentType);
		}
		b.content(corpo.getBytes(StandardCharsets.UTF_8));
		return chamar(b);
	}

	private record Alvo(String metodo, String url) {
	}

	private List<Alvo> rotasDeEscrita() {
		long id = semearNumero(inst("alvo"));
		return List.of(new Alvo("POST", "/api/numeros"), new Alvo("PATCH", "/api/numeros/" + id));
	}

	private void jsonInvalido(MvcResult r) {
		espera422Pydantic(r, "json_invalid", "JSON decode error", null, "body", 1);
	}

	@Test
	void ca02_17_json_invalido_sem_token_da_422_json_invalid_e_nao_grava_auditoria() {
		for (Alvo a : rotasDeEscrita()) {
			jsonInvalido(enviarComTipo(a.metodo(), a.url(), null, "{", "application/json"));
		}
		assertThat(auditoriaDeNumeros()).isEmpty();
		assertThat(evo.pedidos()).isEmpty();
	}

	@Test
	void ca02_17_json_invalido_com_token_ruim_tambem_da_422_e_sem_auditoria() {
		for (Alvo a : rotasDeEscrita()) {
			jsonInvalido(enviarComTipo(a.metodo(), a.url(), "lixo", "{", "application/json"));
		}
		assertThat(auditoriaDeNumeros()).isEmpty();
	}

	@Test
	void ca02_17_json_invalido_com_usuario_so_ver_da_422_nao_403_e_audita_422() {
		long id = criarUsuario("so-ver", Map.of("numeros", "ver"));
		for (Alvo a : rotasDeEscrita()) {
			jsonInvalido(enviarComTipo(a.metodo(), a.url(), tokenDoUsuario(id), "{", "application/json"));
		}
		var l = auditoriaDeNumeros();
		assertThat(l).hasSize(2);
		assertThat(l).allSatisfy(x -> assertThat(x.get("status")).isEqualTo(422L));
		assertThat(l).extracting(x -> x.get("metodo")).containsExactly("POST", "PATCH");
		assertThat(l).extracting(x -> x.get("rota")).containsExactly("/api/numeros", "/api/numeros/{id}");
	}

	@Test
	void ca02_17_json_invalido_com_o_dono_da_422_e_audita_422() {
		for (Alvo a : rotasDeEscrita()) {
			jsonInvalido(enviarComTipo(a.metodo(), a.url(), tokenDoDono(), "{", "application/json"));
		}
		var l = auditoriaDeNumeros();
		assertThat(l).hasSize(2);
		assertThat(l).allSatisfy(x -> {
			assertThat(x.get("status")).isEqualTo(422L);
			assertThat(x.get("login")).isEqualTo("master");
		});
		assertThat(contarNumeros()).isEqualTo(2);
		assertThat(evo.pedidos()).isEmpty();
	}

	@Test
	void ca02_17_json_valido_com_text_plain_e_o_dono_da_422_model_attributes_type() {
		for (Alvo a : rotasDeEscrita()) {
			var r = enviarComTipo(a.metodo(), a.url(), tokenDoDono(), VALIDO, "text/plain");
			espera422Pydantic(r, "model_attributes_type", MSG_BYTES, null, "body");
		}
		assertThat(auditoriaDeNumeros()).extracting(x -> x.get("status")).containsExactly(422L, 422L);
		assertThat(contarNumeros()).isEqualTo(2);
	}

	@Test
	void ca02_17_json_valido_sem_content_type_e_o_dono_da_422_model_attributes_type() {
		for (Alvo a : rotasDeEscrita()) {
			var r = enviarComTipo(a.metodo(), a.url(), tokenDoDono(), VALIDO, null);
			espera422Pydantic(r, "model_attributes_type", MSG_BYTES, null, "body");
		}
		assertThat(auditoriaDeNumeros()).extracting(x -> x.get("status")).containsExactly(422L, 422L);
		assertThat(contarNumeros()).isEqualTo(2);
	}

	@Test
	void ca02_17_content_type_mais_json_vale_como_json() {
		var r = enviarComTipo("POST", "/api/numeros", tokenDoDono(), VALIDO.replace("nova-1", "inexistente"),
				"application/vnd.api+json");
		// vale como JSON: passa da validação do corpo (o que vier depois é regra de negócio, não 422 de corpo)
		assertThat(texto(r)).doesNotContain("model_attributes_type").doesNotContain("json_invalid");
	}

	@Test
	void ca02_17_sem_token_com_text_plain_e_corpo_valido_da_401_e_nao_422() {
		for (Alvo a : rotasDeEscrita()) {
			var r = enviarComTipo(a.metodo(), a.url(), null, VALIDO, "text/plain");
			assertThat(status(r)).as(texto(r)).isEqualTo(401);
		}
		assertThat(auditoriaDeNumeros()).isEmpty();
	}

	@Test
	void ca02_17_so_ver_com_text_plain_da_403_e_audita_403() {
		long id = criarUsuario("so-ver", Map.of("numeros", "ver"));
		var r = enviarComTipo("POST", "/api/numeros", tokenDoUsuario(id), VALIDO, "text/plain");
		espera(r, 403, "numeros");
		assertThat(auditoriaDeNumeros()).extracting(x -> x.get("status")).containsExactly(403L);
	}

	@Test
	void ca02_17_corpo_json_valido_com_campo_invalido_sem_token_da_401_a_validacao_vem_depois() {
		for (Alvo a : rotasDeEscrita()) {
			var r = enviarComTipo(a.metodo(), a.url(), null,
					a.metodo().equals("POST") ? "{\"instancia\":\"Teste\",\"apelido\":\"x\"}" : "{\"apelido\":123}",
					"application/json");
			assertThat(status(r)).as(texto(r)).isEqualTo(401);
		}
		assertThat(auditoriaDeNumeros()).isEmpty();
	}

	@Test
	void ca02_17_corpo_json_valido_com_campo_invalido_e_so_ver_da_403_nao_422() {
		long id = criarUsuario("so-ver", Map.of("numeros", "ver"));
		var r = enviarComTipo("POST", "/api/numeros", tokenDoUsuario(id),
				"{\"instancia\":\"Teste\",\"apelido\":\"x\"}", "application/json");
		espera(r, 403, "numeros");
		assertThat(auditoriaDeNumeros()).extracting(x -> x.get("status")).containsExactly(403L);
	}

	// --- teto de 1 MiB (decisão de 2026-11-15 em docs/pendencias.md): 413 antes de json_invalid, token e permissão ---

	private static final int TETO = 1_048_576;

	private static String corpoDe(int bytes, String prefixo) {
		var sb = new StringBuilder(prefixo);
		while (sb.length() < bytes) {
			sb.append(' ');
		}
		return sb.toString();
	}

	private void espera413(MvcResult r) {
		assertThat(status(r)).as(texto(r)).isEqualTo(413);
		assertThat(texto(r).replaceAll("\s*([:{}])\s*", "$1")).isEqualTo("{\"detail\":\"Corpo grande demais\"}");
	}

	private static final String CAB_LENGTH = "X-Teste-Content-Length";

	@org.springframework.beans.factory.annotation.Autowired
	private org.springframework.web.context.WebApplicationContext contexto;

	/**
	 * MockMvc com um filtro que faz getContentLengthLong() devolver o valor declarado no cabecalho de teste (-1 = sem
	 * Content-Length, como chunked), seja qual for o corpo: o MockHttpServletRequest sempre usa o tamanho real.
	 */
	private MvcResult enviarComLength(String metodo, String url, String token, byte[] corpo, String length) {
		long declarado = Long.parseLong(length);
		jakarta.servlet.Filter filtro = (req, res, cadeia) -> cadeia.doFilter(
				new jakarta.servlet.http.HttpServletRequestWrapper((jakarta.servlet.http.HttpServletRequest) req) {
					@Override
					public long getContentLengthLong() {
						return declarado;
					}

					@Override
					public int getContentLength() {
						return (int) Math.min(declarado, Integer.MAX_VALUE);
					}
				}, res);
		var b = MockMvcRequestBuilders.request(HttpMethod.valueOf(metodo), url).contentType("application/json");
		if (token != null) {
			b.header("Authorization", "Bearer " + token);
		}
		b.content(corpo);
		try {
			return org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup(contexto)
					.addFilters(filtro).build().perform(b).andReturn();
		} catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}

	@Test
	void ca02_17_teto_content_length_acima_do_teto_sem_token_da_413() {
		for (Alvo a : rotasDeEscrita()) {
			espera413(enviarComLength(a.metodo(), a.url(), null, "{".getBytes(StandardCharsets.UTF_8),
					String.valueOf(TETO + 1)));
		}
	}

	@Test
	void ca02_17_teto_content_length_acima_do_teto_com_token_do_dono_da_413() {
		for (Alvo a : rotasDeEscrita()) {
			espera413(enviarComLength(a.metodo(), a.url(), tokenDoDono(), "{".getBytes(StandardCharsets.UTF_8),
					String.valueOf(TETO + 1)));
		}
	}

	@Test
	void ca02_17_teto_content_length_acima_do_teto_com_usuario_so_ver_da_413_nao_403() {
		long id = criarUsuario("so-ver", Map.of("numeros", "ver"));
		for (Alvo a : rotasDeEscrita()) {
			espera413(enviarComLength(a.metodo(), a.url(), tokenDoUsuario(id), "{".getBytes(StandardCharsets.UTF_8),
					String.valueOf(TETO + 1)));
		}
	}

	@Test
	void ca02_17_teto_content_length_enorme_da_413_sem_ler_o_corpo() {
		espera413(enviarComLength("POST", "/api/numeros", null, new byte[0], String.valueOf(Long.MAX_VALUE)));
	}

	@Test
	void ca02_17_teto_corpo_real_de_um_mib_mais_um_da_413() {
		byte[] corpo = corpoDe(TETO + 1, "{").getBytes(StandardCharsets.UTF_8);
		for (Alvo a : rotasDeEscrita()) {
			espera413(enviarComTipo(a.metodo(), a.url(), null, new String(corpo, StandardCharsets.UTF_8),
					"application/json"));
		}
	}

	@Test
	void ca02_17_teto_corpo_de_um_mib_mais_um_sem_content_length_da_413() {
		byte[] corpo = corpoDe(TETO + 1, "{").getBytes(StandardCharsets.UTF_8);
		for (Alvo a : rotasDeEscrita()) {
			espera413(enviarComLength(a.metodo(), a.url(), null, corpo, "-1"));
		}
	}

	@Test
	void ca02_17_teto_corpo_exatamente_no_teto_nao_da_413_da_o_que_a_validacao_disser() {
		String exato = corpoDe(TETO, "{");
		assertThat(exato.getBytes(StandardCharsets.UTF_8)).hasSize(TETO);
		for (Alvo a : rotasDeEscrita()) {
			var r = enviarComTipo(a.metodo(), a.url(), tokenDoDono(), exato, "application/json");
			assertThat(status(r)).as(texto(r)).isEqualTo(422);
			assertThat(texto(r)).contains("json_invalid");
		}
		// e válido no teto: passa do limite (o que vier é regra de negócio, nunca 413)
		String valido = "{\"instancia\":\"teto-1\",\"apelido\":\"T\"" + " ".repeat(TETO - 1 - "{\"instancia\":\"teto-1\",\"apelido\":\"T\"".length()) + "}";
		assertThat(valido.getBytes(StandardCharsets.UTF_8)).hasSize(TETO);
		var r = enviarComTipo("POST", "/api/numeros", tokenDoDono(), valido, "application/json");
		assertThat(status(r)).as(texto(r)).isNotEqualTo(413);
	}

	@Test
	void ca02_17_teto_413_nao_grava_auditoria_nem_toca_a_tabela_numero() {
		long id = criarUsuario("so-ver", Map.of("numeros", "ver"));
		var alvos = rotasDeEscrita();
		long antes = contarNumeros();
		for (Alvo a : alvos) {
			for (String token : new String[] { null, tokenDoDono(), tokenDoUsuario(id) }) {
				espera413(enviarComLength(a.metodo(), a.url(), token, "{".getBytes(StandardCharsets.UTF_8),
						String.valueOf(TETO + 1)));
			}
			espera413(enviarComTipo(a.metodo(), a.url(), tokenDoDono(), corpoDe(TETO + 1, "{"), "application/json"));
		}
		assertThat(auditoriaDeNumeros()).isEmpty();
		assertThat(contarNumeros()).isEqualTo(antes);
		assertThat(evo.pedidos()).isEmpty();
	}

	@Test
	void ca02_17_teto_vem_antes_do_json_invalid_corpo_malformado_acima_do_teto_da_413() {
		for (Alvo a : rotasDeEscrita()) {
			espera413(enviarComTipo(a.metodo(), a.url(), null, corpoDe(TETO + 1, "{nao json"), "application/json"));
			espera413(enviarComTipo(a.metodo(), a.url(), tokenDoDono(), corpoDe(TETO + 1, "{nao json"),
					"application/json"));
		}
	}

	@Test
	void ca02_17_teto_vale_tambem_com_text_plain_e_sem_content_type() {
		espera413(enviarComTipo("POST", "/api/numeros", tokenDoDono(), corpoDe(TETO + 1, "x"), "text/plain"));
		espera413(enviarComTipo("POST", "/api/numeros", null, corpoDe(TETO + 1, "x"), null));
	}

	// --- FormContentFilter (Spring Boot): lê o corpo form-urlencoded de PUT/PATCH/DELETE antes do interceptador ---

	private static final String FORM = "application/x-www-form-urlencoded";

	@Test
	void ca02_17_patch_form_urlencoded_com_json_e_o_dono_da_422_model_attributes_type_e_nao_muda_a_linha() {
		long id = semearNumero(inst("form1"));
		var antes = linha(id);
		var r = enviarComTipo("PATCH", "/api/numeros/" + id, tokenDoDono(), "{\"apelido\":\"Z\"}", FORM);
		espera422Pydantic(r, "model_attributes_type", MSG_BYTES, null, "body");
		assertThat(linha(id)).isEqualTo(antes);
	}

	@Test
	void ca02_17_patch_form_urlencoded_no_formato_de_formulario_e_o_dono_da_422_model_attributes_type() {
		long id = semearNumero(inst("form2"));
		var antes = linha(id);
		var r = enviarComTipo("PATCH", "/api/numeros/" + id, tokenDoDono(), "apelido=Z", FORM);
		espera422Pydantic(r, "model_attributes_type", MSG_BYTES, null, "body");
		assertThat(linha(id)).isEqualTo(antes);
	}

	/** Request que conta os bytes realmente lidos do corpo (getInputStream e getReader). */
	private static final class Contador extends org.springframework.mock.web.MockHttpServletRequest {
		final java.util.concurrent.atomic.AtomicLong lidos = new java.util.concurrent.atomic.AtomicLong();

		@Override
		public jakarta.servlet.ServletInputStream getInputStream() {
			var in = super.getInputStream();
			return new jakarta.servlet.ServletInputStream() {
				@Override
				public int read() throws java.io.IOException {
					int b = in.read();
					if (b >= 0) {
						lidos.incrementAndGet();
					}
					return b;
				}

				@Override
				public int read(byte[] buf, int off, int len) throws java.io.IOException {
					int n = in.read(buf, off, len);
					if (n > 0) {
						lidos.addAndGet(n);
					}
					return n;
				}

				@Override
				public boolean isFinished() {
					return in.isFinished();
				}

				@Override
				public boolean isReady() {
					return in.isReady();
				}

				@Override
				public void setReadListener(jakarta.servlet.ReadListener l) {
					in.setReadListener(l);
				}
			};
		}
	}

	private long lidosNoFiltro(String metodo, String url, byte[] corpo, int[] status) {
		var req = new Contador();
		var b = MockMvcRequestBuilders.request(HttpMethod.valueOf(metodo), url).contentType(FORM).content(corpo)
				.with(original -> {
					req.setMethod(original.getMethod());
					req.setRequestURI(original.getRequestURI());
					req.setContentType(FORM);
					req.setContent(corpo);
					return req;
				});
		var r = chamar(b);
		status[0] = status(r);
		return req.lidos.get();
	}

	@Test
	void ca02_17_patch_form_urlencoded_sem_token_acima_do_teto_da_413() {
		long id = semearNumero(inst("form3"));
		var r = enviarComTipo("PATCH", "/api/numeros/" + id, null, corpoDe(TETO + 1, "a=b&c="), FORM);
		espera413(r);
	}

	@Test
	void ca02_17_patch_form_urlencoded_sem_token_acima_do_teto_nao_le_mais_que_o_teto() {
		long id = semearNumero(inst("form4"));
		int[] st = new int[1];
		long lidos = lidosNoFiltro("PATCH", "/api/numeros/" + id,
				corpoDe(TETO + 1, "a=b&c=").getBytes(StandardCharsets.UTF_8), st);
		assertThat(lidos).as("bytes lidos (status " + st[0] + ")").isLessThanOrEqualTo(TETO);
	}

	@Test
	void ca02_17_delete_form_urlencoded_sem_token_acima_do_teto_nao_le_mais_que_o_teto() {
		long id = semearNumero(inst("form5"));
		int[] st = new int[1];
		long lidos = lidosNoFiltro("DELETE", "/api/numeros/" + id,
				corpoDe(TETO + 1, "a=b&c=").getBytes(StandardCharsets.UTF_8), st);
		assertThat(lidos).as("bytes lidos (status " + st[0] + ")").isLessThanOrEqualTo(TETO);
		assertThat(linha(id)).isNotNull();
	}

	@Test
	void ca02_17_put_form_urlencoded_sem_token_acima_do_teto_nao_le_mais_que_o_teto() {
		long id = semearNumero(inst("form6"));
		int[] st = new int[1];
		long lidos = lidosNoFiltro("PUT", "/api/numeros/" + id,
				corpoDe(TETO + 1, "a=b&c=").getBytes(StandardCharsets.UTF_8), st);
		assertThat(lidos).as("bytes lidos (status " + st[0] + ")").isLessThanOrEqualTo(TETO);
	}
}
