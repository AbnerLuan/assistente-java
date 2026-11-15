package br.com.confirmia.assistente.logs;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.nucleo.TesteBase;
import tools.jackson.databind.JsonNode;

/**
 * CA01.7: os parâmetros aceitos pelo Java são exatamente os do OpenAPI exportado do FastAPI, com os mesmos limites.
 * O teste lê o JSON e sonda o Java nas bordas de cada parâmetro.
 */
class ContratoDeLogsTest extends TesteBase {

	private static final Path CONTRATO = Path.of("docs/contrato/openapi-python-atendimento.json");

	private JsonNode operacao(String rota) throws Exception {
		return JSON.readTree(Files.readString(CONTRATO)).get("paths").get(rota).get("get");
	}

	private static JsonNode esquema(JsonNode parametro) {
		JsonNode s = parametro.get("schema");
		if (s.has("anyOf")) {
			for (JsonNode ramo : s.get("anyOf")) {
				if (!"null".equals(ramo.path("type").asString())) {
					return ramo;
				}
			}
		}
		return s;
	}

	private List<JsonNode> consulta(String rota) throws Exception {
		var lista = new ArrayList<JsonNode>();
		operacao(rota).get("parameters").forEach(p -> {
			if (p.get("in").asString().equals("query")) {
				lista.add(p);
			}
		});
		return lista;
	}

	private boolean aceita(String nome, String valor) {
		return status(pegarComoDono(nome, valor)) == 200;
	}

	@Test
	void ca01_7_os_nomes_dos_parametros_sao_os_do_contrato() throws Exception {
		Set<String> doContrato = new TreeSet<>();
		consulta("/api/logs").forEach(p -> doContrato.add(p.get("name").asString()));
		assertThat(doContrato).containsExactlyInAnyOrderElementsOf(new TreeSet<>(ParametrosDeLogs.NOMES));
		assertThat(consulta("/api/logs/origens")).isEmpty();
	}

	@Test
	void ca01_7_a_rota_e_o_metodo_existem_no_contrato_e_so_get() throws Exception {
		var caminhos = JSON.readTree(Files.readString(CONTRATO)).get("paths");
		for (String rota : new String[] { "/api/logs", "/api/logs/origens" }) {
			assertThat(caminhos.get(rota).propertyNames()).containsExactly("get");
		}
	}

	@Test
	void ca01_7_limites_e_padroes_de_cada_parametro_batem_com_o_contrato() throws Exception {
		semear(momento(0), "INFO", "o", "m");
		for (JsonNode p : consulta("/api/logs")) {
			String nome = p.get("name").asString();
			JsonNode e = esquema(p);
			assertThat(p.get("required").asBoolean()).as(nome + " obrigatório").isFalse();
			if (e.has("enum")) {
				for (JsonNode valor : e.get("enum")) {
					assertThat(aceita(nome, valor.asString())).as(nome + "=" + valor).isTrue();
				}
				assertThat(aceita(nome, "FORA_DA_LISTA")).as(nome + " fora da lista").isFalse();
			}
			if (e.has("maxLength")) {
				int max = e.get("maxLength").asInt();
				String doTamanho = nome.equals("origem") ? "a".repeat(max) : nome.equals("busca") ? "a".repeat(max) : "2026-10-10";
				if (nome.equals("desde") || nome.equals("ate")) {
					doTamanho = "2026-10-10T10:00:00." + "0".repeat(max - 20); // 40 caracteres, data válida
					assertThat(doTamanho).hasSize(max);
				}
				assertThat(aceita(nome, doTamanho)).as(nome + " com " + max).isTrue();
				assertThat(aceita(nome, doTamanho + "0")).as(nome + " com " + (max + 1)).isFalse();
			}
			if (e.has("pattern")) {
				var padrao = Pattern.compile(e.get("pattern").asString());
				assertThat(padrao.matcher("abc.def-1_x").find()).isTrue();
				assertThat(aceita(nome, "abc.def-1_x")).isTrue();
				assertThat(padrao.matcher("a b").find()).isFalse();
				assertThat(aceita(nome, "a b")).isFalse();
				assertThat(aceita(nome, "a%")).isFalse();
			}
			if (e.has("minimum")) {
				long minimo = e.get("minimum").asLong();
				assertThat(aceita(nome, "" + minimo)).as(nome + " no mínimo").isTrue();
				assertThat(aceita(nome, "" + (minimo - 1))).as(nome + " abaixo do mínimo").isFalse();
			}
			if (e.has("maximum")) {
				String maximo = e.get("maximum").asString();
				assertThat(aceita(nome, maximo)).as(nome + " no máximo").isTrue();
				assertThat(aceita(nome, new java.math.BigInteger(maximo).add(java.math.BigInteger.ONE).toString()))
					.as(nome + " acima do máximo").isFalse();
			}
			if (e.path("type").asString().equals("boolean")) {
				assertThat(aceita(nome, "true")).isTrue();
				assertThat(aceita(nome, "talvez")).isFalse();
			}
		}
	}

	@Test
	void ca01_7_os_padroes_do_contrato_sao_o_que_o_java_usa() throws Exception {
		for (JsonNode p : consulta("/api/logs")) {
			if (p.get("name").asString().equals("origem")) {
				assertThat(esquema(p).get("pattern").asString()).isEqualTo("^" + ParametrosDeLogs.ORIGEM.pattern() + "$");
			}
		}
	}

	@Test
	void ca01_7_padroes_do_contrato_nivel_limite_e_auto() throws Exception {
		for (int i = 0; i < 250; i++) {
			semear(momento(0), i % 2 == 0 ? "INFO" : "ERROR", "o", "m" + i);
		}
		for (JsonNode p : consulta("/api/logs")) {
			String nome = p.get("name").asString();
			JsonNode padrao = esquema(p).get("default") != null ? esquema(p).get("default") : p.get("schema").get("default");
			if (nome.equals("limite")) {
				assertThat(padrao.asInt()).isEqualTo(200);
				assertThat(ids(pegarComoDono())).hasSize(padrao.asInt());
			}
			if (nome.equals("nivel")) {
				assertThat(padrao.asString()).isEqualTo("INFO");
				assertThat(ids(pegarComoDono())).isEqualTo(ids(pegarComoDono("nivel", padrao.asString())));
			}
			if (nome.equals("auto")) {
				assertThat(padrao.asBoolean()).isFalse();
				jdbc.sql("DELETE FROM painel_auditoria").update();
				pegarComoDono();
				assertThat(alvos()).containsExactly("{\"nivel\": \"INFO\"}"); // sem auto = leitura manual
			}
		}
	}

	@Test
	void ca01_7_respostas_do_contrato_200_e_422() throws Exception {
		for (String rota : new String[] { "/api/logs", "/api/logs/origens" }) {
			var respostas = operacao(rota).get("responses");
			assertThat(respostas.propertyNames()).containsExactlyInAnyOrder("200", "422");
		}
	}
}
