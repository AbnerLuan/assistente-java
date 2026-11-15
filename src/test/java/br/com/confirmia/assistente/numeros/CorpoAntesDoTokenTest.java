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
}
