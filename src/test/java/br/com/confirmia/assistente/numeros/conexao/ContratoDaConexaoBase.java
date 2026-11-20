package br.com.confirmia.assistente.numeros.conexao;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

/**
 * CA07.23: caminhos, metodos, parametros e corpos das 3 rotas sao os de docs/contrato/openapi-python-*.json nos dois
 * perfis. Complementa o ContratoDeNumerosBase da spec 02, que cobre as 7 rotas anteriores.
 */
abstract class ContratoDaConexaoBase extends BaseDeConexao {

	private JsonNode contrato() throws Exception {
		return JSON.readTree(Files.readString(Path.of("docs/contrato/openapi-python-" + (atendimento() ? "atendimento" : "pessoal") + ".json")));
	}

	@Test
	void ca07_23_as_tres_rotas_estao_no_contrato_com_os_metodos_certos_e_o_java_as_tem() throws Exception {
		var paths = contrato().get("paths");
		assertThat(paths.get("/api/numeros/conectar-novo").has("post")).isTrue();
		assertThat(paths.get("/api/numeros/{id}/qr").has("get")).isTrue();
		assertThat(paths.get("/api/numeros/{id}/reconectar").has("post")).isTrue();
		long id = semearNumero(inst("c1"));
		evo.instancia(inst("c1"), "open", JID_A);
		assertThat(status(enviar("GET", "/api/numeros/" + id + "/qr", tokenDoDono(), null))).isEqualTo(200);
		assertThat(status(enviar("POST", "/api/numeros/" + id + "/reconectar", tokenDoDono(), null))).isEqualTo(200);
		assertThat(status(enviar("POST", "/api/numeros/conectar-novo", tokenDoDono(),
				corpoJson("instancia", inst("c2"), "apelido", "C2")))).isEqualTo(201);
		// metodos fora do contrato dao 405 com o detail do FastAPI
		for (String[] fora : new String[][] { { "POST", "/api/numeros/" + id + "/qr" }, { "GET", "/api/numeros/" + id + "/reconectar" },
				{ "PUT", "/api/numeros/" + id + "/qr" }, { "DELETE", "/api/numeros/" + id + "/reconectar" },
				{ "GET", "/api/numeros/conectar-novo" } }) {
			var r = enviar(fora[0], fora[1], tokenDoDono(), null);
			assertThat(status(r)).as(fora[0] + " " + fora[1]).isEqualTo(405);
			assertThat(corpo(r).get("detail").asString()).isEqualTo("Method Not Allowed");
		}
	}

	@Test
	void ca07_23_o_parametro_id_e_o_header_authorization_sao_os_do_contrato() throws Exception {
		var raiz = contrato();
		for (String[] rota : new String[][] { { "/api/numeros/{id}/qr", "get" }, { "/api/numeros/{id}/reconectar", "post" } }) {
			var parametros = raiz.get("paths").get(rota[0]).get(rota[1]).get("parameters");
			boolean id = false;
			boolean header = false;
			for (JsonNode p : parametros) {
				if (p.get("in").asString().equals("path")) {
					id = true;
					assertThat(p.get("name").asString()).isEqualTo("id");
					assertThat(p.get("schema").get("type").asString()).isEqualTo("integer");
					assertThat(p.get("schema").get("minimum").asLong()).isEqualTo(1);
					assertThat(p.get("schema").get("maximum").asLong()).isEqualTo(Long.MAX_VALUE);
				}
				else if (p.get("in").asString().equals("header")) {
					header = true;
					assertThat(p.get("required").asBoolean()).isFalse();
				}
			}
			assertThat(id && header).isTrue();
			var r = enviar(rota[1].toUpperCase(), rota[0].replace("{id}", "1"), null, null);
			assertThat(status(r)).as(rota[0]).isEqualTo(401);
		}
	}

	@Test
	void ca07_23_o_corpo_do_conectar_novo_segue_o_NumeroIn_do_contrato() throws Exception {
		var raiz = contrato();
		var corpo = raiz.get("paths").get("/api/numeros/conectar-novo").get("post").get("requestBody");
		assertThat(corpo.get("required").asBoolean()).isTrue();
		var esquema = raiz.at(corpo.get("content").get("application/json").get("schema").get("$ref").asString().substring(1));
		assertThat(esquema.get("properties").get("instancia").get("pattern").asString()).isEqualTo("^[a-z0-9_-]{1,40}$");
		assertThat(esquema.get("properties").get("apelido").get("maxLength").asInt()).isEqualTo(100);
		assertThat(esquema.get("properties").get("apelido").get("minLength").asInt()).isEqualTo(1);
		// campo obrigatorio ausente: 422 missing com o loc certo
		for (String falta : new String[] { "instancia", "apelido" }) {
			var campos = new java.util.LinkedHashMap<String, Object>();
			campos.put("instancia", inst("c1"));
			campos.put("apelido", "A");
			campos.remove(falta);
			espera422Pydantic(post("/api/numeros/conectar-novo", JSON.writeValueAsString(campos)), "missing", "Field required", null,
					"body", falta);
		}
		// apelido no limite de 100 passa e com 101 da 422 string_too_long
		assertThat(status(post("/api/numeros/conectar-novo", corpoJson("instancia", inst("c3"), "apelido", "a".repeat(100))))).isEqualTo(201);
		var r = post("/api/numeros/conectar-novo", corpoJson("instancia", inst("c4"), "apelido", "a".repeat(101)));
		espera422Pydantic(r, "string_too_long", "String should have at most 100 characters", null, "body", "apelido");
		// extras sao ignorados
		assertThat(status(post("/api/numeros/conectar-novo",
				corpoJson("instancia", inst("c5"), "apelido", "A", "principal", true, "extra", 1)))).isEqualTo(201);
		assertThat(linha(inst("c5")).get("principal")).isEqualTo(0);
	}

	@Test
	void ca07_23_instancia_no_limite_de_40_passa_e_com_41_da_422() {
		String nome = atendimento() ? "atend-" + "a".repeat(34) : "a".repeat(40);
		assertThat(nome).hasSize(40);
		// o token do webhook so existe para nomes conhecidos: aqui basta o 201 do conectar-novo
		assertThat(status(post("/api/numeros/conectar-novo", corpoJson("instancia", nome, "apelido", "A")))).isEqualTo(201);
		var r = post("/api/numeros/conectar-novo", corpoJson("instancia", nome + "a", "apelido", "A"));
		assertThat(status(r)).isEqualTo(422);
		assertThat(corpo(r).get("detail").get(0).get("type").asString()).isEqualTo("string_pattern_mismatch");
	}
}
