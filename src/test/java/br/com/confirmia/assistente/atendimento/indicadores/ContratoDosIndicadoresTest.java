package br.com.confirmia.assistente.atendimento.indicadores;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

/**
 * CA15.22 (spec 15): parametros, corpo e status das 7 rotas iguais a docs/contrato/openapi-python-atendimento.json (exportado do
 * FastAPI), e nenhuma delas no openapi-python-pessoal.json. O contrato e lido do repo e cada limite declarado vira uma sonda contra a
 * rota Java: minimum-1 e maximum+1 dao 422, maxLength+1 da 422, enum fora da lista da 422 e cada valor do enum passa.
 */
class ContratoDosIndicadoresTest extends BaseDosIndicadores {

	private static final List<String> ROTAS = List.of("/api/atendimento/indicadores", "/api/atendimento/indicadores.csv",
			"/api/atendimento/indicadores/sem-resposta", "/api/atendimento/sugestoes", "/api/atendimento/sugestoes/resumo",
			"/api/atendimento/sugestoes/{pedido_id}/avaliacao", "/api/atendimento/numeros/{numero_id}/custos");

	private static JsonNode contrato(String arquivo) throws Exception {
		return JSON.readTree(Files.readString(Path.of("docs/contrato/" + arquivo), StandardCharsets.UTF_8));
	}

	/** O schema do parametro sem o anyOf [X, null] do pydantic. */
	private static JsonNode miolo(JsonNode schema) {
		if (schema.has("anyOf")) {
			for (JsonNode s : schema.path("anyOf")) {
				if (!"null".equals(s.path("type").asString())) {
					return s;
				}
			}
		}
		return schema;
	}

	@Test
	void ca15_22_as_sete_rotas_estao_no_contrato_do_atendimento_e_nenhuma_no_do_pessoal() throws Exception {
		var atend = contrato("openapi-python-atendimento.json").path("paths");
		var pessoal = contrato("openapi-python-pessoal.json").path("paths");
		for (String rota : ROTAS) {
			assertThat(atend.has(rota)).as(rota).isTrue();
			assertThat(pessoal.has(rota)).as("PESSOAL " + rota).isFalse();
		}
	}

	@Test
	void ca15_22_cada_limite_do_contrato_e_respeitado_pela_rota_java() throws Exception {
		var paths = contrato("openapi-python-atendimento.json").path("paths");
		var falhas = new ArrayList<String>();
		for (String rota : List.of("/api/atendimento/indicadores", "/api/atendimento/indicadores.csv",
				"/api/atendimento/indicadores/sem-resposta", "/api/atendimento/sugestoes", "/api/atendimento/sugestoes/resumo")) {
			var op = paths.path(rota).path("get");
			for (JsonNode p : op.path("parameters")) {
				if (!"query".equals(p.path("in").asString())) {
					continue;
				}
				String nome = p.path("name").asString();
				var s = miolo(p.path("schema"));
				String base = rota.substring("/api/atendimento".length());
				if (s.has("minimum")) {
					sonda(falhas, base, nome, String.valueOf(s.path("minimum").asLong() - 1), 422);
				}
				if (s.has("maximum") && s.path("maximum").asLong() < Long.MAX_VALUE) {
					sonda(falhas, base, nome, String.valueOf(s.path("maximum").asLong() + 1), 422);
				}
				if (s.has("maximum") && s.path("maximum").asLong() == Long.MAX_VALUE) {
					sonda(falhas, base, nome, "9223372036854775808", 422);
				}
				if (s.has("maxLength")) {
					sonda(falhas, base, nome, "9".repeat(s.path("maxLength").asInt() + 1), 422);
				}
				if (s.has("enum")) {
					sonda(falhas, base, nome, "FORA_DO_ENUM", 422);
					for (JsonNode v : s.path("enum")) {
						var r = obter(base, nome, v.asString());
						if (r.status() != 200) {
							falhas.add(base + "?" + nome + "=" + v.asString() + " -> " + r.status());
						}
					}
				}
				if ("boolean".equals(s.path("type").asString())) {
					sonda(falhas, base, nome, "talvez", 422);
				}
				if ("integer".equals(s.path("type").asString())) {
					sonda(falhas, base, nome, "abc", 422);
					sonda(falhas, base, nome, "1.5", 422);
				}
			}
		}
		assertThat(falhas).isEmpty();
	}

	private void sonda(List<String> falhas, String base, String nome, String valor, int esperado) {
		var r = obter(base, nome, valor);
		if (r.status() != esperado) {
			falhas.add(base + "?" + nome + "=" + (valor.length() > 20 ? valor.substring(0, 20) + "..." : valor) + " -> " + r.status() + " (esperado "
					+ esperado + ")");
		}
	}

	@Test
	void ca15_22_parametro_de_caminho_inteiro_de_1_a_2_63_menos_1_na_avaliacao_e_nos_custos() throws Exception {
		var paths = contrato("openapi-python-atendimento.json").path("paths");
		for (String rota : List.of("/api/atendimento/sugestoes/{pedido_id}/avaliacao", "/api/atendimento/numeros/{numero_id}/custos")) {
			var op = paths.path(rota);
			var parametros = op.has("post") ? op.path("post").path("parameters") : op.path("get").path("parameters");
			JsonNode p = null;
			for (JsonNode x : parametros) {
				if ("path".equals(x.path("in").asString())) {
					p = x;
				}
			}
			assertThat(p).as(rota).isNotNull();
			assertThat(p.path("schema").path("minimum").asLong()).isEqualTo(1);
			assertThat(p.path("schema").path("maximum").asLong()).isEqualTo(Long.MAX_VALUE);
		}
		for (String id : List.of("0", "9223372036854775808", "abc")) {
			assertThat(get("/numeros/" + id + "/custos").status()).as(id).isEqualTo(422);
			assertThat(post("/sugestoes/" + id + "/avaliacao", "{\"avaliacao\":\"boa\"}").status()).as(id).isEqualTo(422);
		}
		assertThat(get("/numeros/9223372036854775807/custos").status()).isEqualTo(404);
	}

	@Test
	void ca15_22_avaliacao_in_tem_additional_properties_false_enum_e_nota_com_max_length_1000() throws Exception {
		var schema = contrato("openapi-python-atendimento.json").path("components").path("schemas").path("AvaliacaoIn");
		assertThat(schema.path("additionalProperties").asBoolean(true)).isFalse();
		assertThat(schema.path("required").toString()).isEqualTo("[\"avaliacao\"]");
		assertThat(schema.path("properties").path("avaliacao").path("enum").toString()).isEqualTo("[\"boa\",\"aceitavel\",\"ruim\"]");
		var nota = miolo(schema.path("properties").path("nota"));
		assertThat(nota.path("maxLength").asInt()).isEqualTo(1000);
		long c = conv(numA, J1);
		long p = ped(c, "2026-10-16T13:00:00").sombra().salvar();
		assertThat(post("/sugestoes/" + p + "/avaliacao", "{\"avaliacao\":\"boa\",\"outro\":1}").tipos422()).containsExactly("extra_forbidden");
		assertThat(post("/sugestoes/" + p + "/avaliacao", "{\"avaliacao\":\"boa\"}").status()).isEqualTo(200);
	}

	@Test
	void ca15_22_status_do_contrato_sao_200_e_422_e_as_respostas_de_validacao_seguem_o_formato_do_fastapi() throws Exception {
		var paths = contrato("openapi-python-atendimento.json").path("paths");
		for (String rota : ROTAS) {
			var op = paths.path(rota);
			var metodo = op.has("get") ? op.path("get") : op.path("post");
			var codigos = new ArrayList<String>();
			metodo.path("responses").propertyNames().forEach(codigos::add);
			assertThat(codigos).as(rota).containsExactly("200", "422");
		}
		var r = obter(SR, "limite", "0");
		assertThat(r.status()).isEqualTo(422);
		var e = r.json().path("detail").get(0);
		assertThat(e.propertyNames()).contains("type", "loc", "msg");
		assertThat(e.path("type").asString()).isEqualTo("greater_than_equal");
		assertThat(e.path("msg").asString()).isEqualTo("Input should be greater than or equal to 1");
		assertThat(e.path("loc").toString()).isEqualTo("[\"query\",\"limite\"]");
		var m = obter(SR, "limite", "201");
		assertThat(m.msgs422()).containsExactly("Input should be less than or equal to 200");
		assertThat(m.tipos422()).containsExactly("less_than_equal");
	}
}
