package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import br.com.confirmia.assistente.central.CentralFalsa.Resp;

/**
 * CA11a.9 (D9): o token "feio", com {@code + / = .} e, o que importa, aspas e barra invertida (que o JSON escapa): a troca pega a
 * forma escapada ({@code json.dumps(token)[1:-1]}) e a crua. Contexto à parte para ter esse token. Os ecos são calculados pelo
 * oráculo do Python ({@link SemTokenDeReferencia}).
 */
@Timeout(180)
class CentralTokenFeioTest extends BaseDaCentral {

	static final String FEIO = "tk_Ab+/9xY=Zq.w-\\\"Lm0123456789";

	@DynamicPropertySource
	static void tokenFeio(DynamicPropertyRegistry registro) {
		sobrescrever("assistente.central-token", FEIO);
	}

	static String quote() {
		// o quote(token, safe="") do Python para esse token
		return "tk_Ab%2B%2F9xY%3DZq.w-%5C%22Lm0123456789";
	}

	static Stream<Arguments> ecos() {
		return Stream.of(Arguments.of("inteiro", "Bearer " + FEIO), Arguments.of("repetido", FEIO + FEIO),
				Arguments.of("maiusculo", FEIO.toUpperCase()), Arguments.of("truncado", FEIO.substring(0, FEIO.length() - 3) + "..."),
				Arguments.of("espacado", String.join(" ", FEIO.split(""))),
				Arguments.of("quebrado", FEIO.substring(0, 13) + "\n" + FEIO.substring(13)), Arguments.of("urlencoded", quote()),
				Arguments.of("json_string", SemTokenDeReferencia.jsonSemAspas(FEIO, true)),
				Arguments.of("json_objeto", "{\"auth\": \"" + SemTokenDeReferencia.jsonSemAspas(FEIO, false) + "\"}"),
				Arguments.of("forma escapada e crua juntas", SemTokenDeReferencia.jsonSemAspas(FEIO, false) + " | " + FEIO));
	}

	// port: test_token_em_partes_nao_volta_ao_claude
	@ParameterizedTest(name = "{0}")
	@MethodSource("ecos")
	void ca11a_9_token_com_aspas_e_barra_em_pedaco_nao_volta_ao_modelo(String rotulo, String eco) {
		central.roteiro(Resp.json(500, Map.of("erro", "x", "mensagem", eco)));
		Exception e = falha("central_lancar", args("central_lancar"));
		String texto = e.getMessage();
		// mais da metade do segredo em sequencia ja e vazamento
		assertThat(texto).as(texto).doesNotContain(FEIO.substring(0, FEIO.length() / 2));
		String esperado = SemTokenDeReferencia.semToken(eco.strip() + " A Central falhou (HTTP 500): " + CentralFalhasTest.TALVEZ_GRAVADO, FEIO);
		assertThat(texto).isEqualTo(esperado);
	}

	// port: test_token_em_json_aninhado_no_resumo
	@Test
	void ca11a_9_token_em_json_aninhado_no_resumo_tambem_na_forma_escapada() throws Exception {
		var corpo = new java.util.LinkedHashMap<String, Object>();
		corpo.put("financas", Map.of("debug", Map.of("headers", List.of("Bearer " + FEIO))));
		corpo.put("texto", "");
		central.roteiro(Resp.json(200, corpo));
		String saida = exec("central_resumo");
		assertThat(saida).isEqualTo("{\"financas\": {\"debug\": {\"headers\": [\"Bearer [token]\"]}}, \"texto\": \"\"}");
		assertThat(saida).doesNotContain(FEIO.substring(0, FEIO.length() / 2));
		assertThat(saida).doesNotContain(SemTokenDeReferencia.jsonSemAspas(FEIO, false));
	}

	@Test
	void ca11a_9_o_cabecalho_authorization_leva_o_token_cru_sem_escape() throws Exception {
		exec("central_resumo");
		assertThat(primeiroPedido().header("authorization")).isEqualTo("Bearer " + FEIO);
	}

	@Test
	void ca11a_9_token_com_aspas_em_json_dentro_de_string_da_resposta() throws Exception {
		// uma string da Central que e um JSON: a forma escapada aparece no meio do texto
		String aninhado = "{\"auth\":\"" + SemTokenDeReferencia.jsonSemAspas(FEIO, true) + "\"}";
		central.roteiro(Resp.json(200, Map.of("texto", aninhado)));
		String saida = exec("central_resumo");
		assertThat(saida).isEqualTo("{\"auth\":\"[token]\"}");
	}
}
