package br.com.confirmia.assistente.isolamento;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * CAF2.19 (spec F2, F2b, D10), o contrato: nenhum {@code openapi-*.json} tem parâmetro (de caminho, query ou cabeçalho), nem campo de corpo ou de
 * resposta, que fale de cliente ou de tenant. O cliente nunca vem do pedido; a prova de comportamento (parâmetro, cabeçalho e corpo forjados não
 * mudam o cliente) está em {@code SessaoEntreClientesTest}.
 */
class ContratoSemClienteTest {

	private static final Pattern DE_CLIENTE = Pattern.compile("(?i).*(tenant|cliente).*");
	private static final JsonMapper JSON = JsonMapper.builder().build();

	@ParameterizedTest
	@ValueSource(strings = {"openapi-pessoal.json", "openapi-atendimento.json", "integracao-openapi.json"})
	void caf2_19_o_contrato_nao_tem_parametro_nem_campo_de_cliente_ou_tenant(String arquivo) throws IOException {
		JsonNode doc = JSON.readTree(Files.readString(Path.of("docs/contrato", arquivo), StandardCharsets.UTF_8));
		var achados = new ArrayList<String>();
		percorrer(doc, "", achados);
		assertThat(achados).as("nomes de parâmetro ou de propriedade que falam de cliente em " + arquivo).isEmpty();
	}

	/** CAF4.25: as três rotas da equipe (F4b) só têm o {@code {id}} do caminho (do cliente ou do acesso, que só a sessão da equipe alcança) e o {@code authorization}. */
	@ParameterizedTest
	@ValueSource(strings = {"openapi-pessoal.json", "openapi-atendimento.json"})
	void caf4_25_as_rotas_da_equipe_so_tem_o_id_do_caminho_e_o_authorization(String arquivo) throws IOException {
		JsonNode paths = JSON.readTree(Files.readString(Path.of("docs/contrato", arquivo), StandardCharsets.UTF_8)).get("paths");
		var parametros = new ArrayList<String>();
		for (String rota : List.of("/api/equipe/clientes", "/api/equipe/clientes/{id}/acesso", "/api/equipe/acessos/{id}")) {
			assertThat(paths.has(rota)).as(rota + " em " + arquivo).isTrue();
			paths.get(rota).properties().forEach(
					metodo -> metodo.getValue().path("parameters").forEach(p -> parametros.add(p.get("in").asString() + ":" + p.get("name").asString())));
		}
		var esperados = new ArrayList<>(List.of("header:authorization", "header:authorization", "path:id", "header:authorization", "path:id"));
		if (arquivo.equals("openapi-atendimento.json")) {
			// a C1 (spec C) acrescenta POST /api/equipe/clientes: só o authorization
			esperados.add("header:authorization");
		}
		assertThat(parametros).containsExactlyInAnyOrderElementsOf(esperados);
	}

	private static void percorrer(JsonNode no, String caminho, List<String> achados) {
		if (no.isObject()) {
			// o nome de um parâmetro: {"name": "...", "in": "query|header|path|cookie"}
			if (no.has("in") && no.has("name") && DE_CLIENTE.matcher(no.get("name").asString()).matches()) {
				achados.add(caminho + " parâmetro " + no.get("name").asString());
			}
			// os campos de um objeto do esquema
			if (no.has("properties")) {
				no.get("properties").propertyNames().forEach(nome -> {
					if (DE_CLIENTE.matcher(nome).matches()) {
						achados.add(caminho + " campo " + nome);
					}
				});
			}
			no.properties().forEach(e -> percorrer(e.getValue(), caminho + "/" + e.getKey(), achados));
		}
		else if (no.isArray()) {
			for (int i = 0; i < no.size(); i++) {
				percorrer(no.get(i), caminho + "/" + i, achados);
			}
		}
	}
}
