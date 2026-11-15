package br.com.confirmia.assistente.webhook;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import tools.jackson.databind.JsonNode;

/**
 * CA03.14: as duas rotas existem com os métodos e os parâmetros de docs/contrato/openapi-python-*.json (lido aqui,
 * como o ContratoDeNumerosBase). As subclasses escolhem o perfil.
 */
abstract class ContratoDoWebhookBase extends BaseDoReceptor {

	private static final String ROTA = "/webhook/evolution/{instancia}/{token}";
	private static final List<String> METODOS = List.of("get", "post", "put", "patch", "delete");

	private JsonNode contrato() throws Exception {
		String perfil = ehAtendimento() ? "atendimento" : "pessoal";
		return JSON.readTree(Files.readString(Path.of("docs/contrato/openapi-python-" + perfil + ".json")));
	}

	private MvcResult enviar(String metodo, String caminho) {
		var b = MockMvcRequestBuilders.request(HttpMethod.valueOf(metodo.toUpperCase()), java.net.URI.create(caminho));
		if (!metodo.equals("get") && !metodo.equals("delete")) {
			b.contentType("application/json").content("{}");
		}
		return chamar(b);
	}

	@Test
	void ca03_14_as_duas_rotas_so_tem_post_no_contrato_e_o_java_so_aceita_post() throws Exception {
		var paths = contrato().get("paths");
		for (String rota : List.of("/webhook", ROTA)) {
			assertThat(paths.has(rota)).as(rota + " está no contrato").isTrue();
			assertThat(paths.get(rota).has("post")).isTrue();
			for (String metodo : METODOS) {
				assertThat(paths.get(rota).has(metodo)).as(metodo + " " + rota + " no contrato")
					.isEqualTo(metodo.equals("post"));
			}
		}
		String p = principal();
		String instanciaToken = "/webhook/evolution/" + p + "/" + token(p);
		for (String metodo : METODOS) {
			if (metodo.equals("post")) {
				continue;
			}
			for (String caminho : List.of("/webhook", instanciaToken)) {
				MvcResult r = enviar(metodo, caminho);
				assertThat(status(r)).as(metodo + " " + caminho).isEqualTo(405);
				assertThat(corpo(r).path("detail").asString()).isEqualTo("Method Not Allowed");
			}
		}
		assertThat(status(enviar("post", instanciaToken))).as("POST existe").isEqualTo(200);
		assertThat(status(enviar("post", "/webhook"))).as("POST /webhook existe").isEqualTo(410);
	}

	@Test
	void ca03_14_parametros_instancia_e_token_sao_obrigatorios_de_caminho_do_tipo_texto() throws Exception {
		JsonNode post = contrato().get("paths").get(ROTA).get("post");
		var parametros = post.get("parameters");
		assertThat(parametros).hasSize(2);
		var nomes = new java.util.ArrayList<String>();
		for (JsonNode par : parametros) {
			nomes.add(par.get("name").asString());
			assertThat(par.get("in").asString()).isEqualTo("path");
			assertThat(par.get("required").asBoolean()).isTrue();
			assertThat(par.get("schema").get("type").asString()).isEqualTo("string");
		}
		assertThat(nomes).containsExactly("instancia", "token");
		assertThat(contrato().get("paths").get("/webhook").get("post").has("parameters")).isFalse();
		assertThat(contrato().get("paths").get("/webhook").get("post").has("requestBody")).isFalse();
		assertThat(post.has("requestBody")).as("o corpo não é declarado: é lido cru").isFalse();
	}

	@Test
	void ca03_14_qualquer_texto_nos_dois_parametros_da_401_e_nunca_422_ou_404() {
		// o Python só dá 422 se faltar parâmetro; texto qualquer é 401
		for (String caminho : List.of("/webhook/evolution/a/b", "/webhook/evolution/%20/%20",
				"/webhook/evolution/" + "z".repeat(300) + "/%C3%A9", "/webhook/evolution/123/456",
				"/webhook/evolution/a.b/c.d", "/webhook/evolution/a;b/c")) {
			MvcResult r = enviar("post", caminho);
			assertThat(status(r)).as(caminho).isEqualTo(401);
			assertThat(corpo(r).toString()).isEqualTo("{\"ok\":false}");
		}
	}

	@Test
	void ca03_14_caminhos_fora_do_contrato_dao_404() {
		assertThat(status(enviar("post", "/webhook/evolution/" + principal() + "/" + token(principal()))))
			.as("controle: a rota do contrato existe").isEqualTo(200);
		for (String caminho : List.of("/webhook/evolution", "/webhook/evolution/", "/webhook/evolution/a/b/c",
				"/webhook/outra/a/b", "/webhooks")) {
			MvcResult r = enviar("post", caminho);
			assertThat(status(r)).as(caminho).isIn(404, 405);
			assertThat(status(r)).isNotEqualTo(200);
		}
	}

	@Test
	void ca03_14_as_duas_rotas_nao_pedem_sessao_do_painel() {
		String p = principal();
		assertThat(status(enviar("post", "/webhook"))).isEqualTo(410);
		assertThat(status(enviar("post", "/webhook/evolution/" + p + "/" + token(p)))).isEqualTo(200);
		assertThat(status(enviar("post", "/webhook/evolution/" + p + "/errado"))).isEqualTo(401);
	}
}
