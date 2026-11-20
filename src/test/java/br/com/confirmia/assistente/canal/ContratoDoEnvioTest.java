package br.com.confirmia.assistente.canal;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import tools.jackson.databind.JsonNode;

/**
 * CA08.33: nenhuma rota nova nem mudada. Toda rota /api/** do Java existe no OpenAPI do Python, e nada de /message, /chat,
 * /lembretes ou /envio foi exposto. (Guarda de regressão: pode passar já na fase vermelha.) As paridades das specs 02, 03 e
 * 07 com 0 diferenças são da verificação ponta a ponta, não destes testes.
 */
class ContratoDoEnvioTest extends BaseDeEnvio {

	@Autowired
	private RequestMappingHandlerMapping mapeamento;

	private TreeSet<String> rotasDoJava() {
		var rotas = new TreeSet<String>();
		for (RequestMappingInfo info : mapeamento.getHandlerMethods().keySet()) {
			var padroes = info.getPathPatternsCondition();
			if (padroes != null) {
				padroes.getPatternValues().forEach(rotas::add);
			}
		}
		return rotas;
	}

	@Test
	void ca08_33_nenhuma_rota_nova_de_envio_ou_de_canal() {
		for (String rota : rotasDoJava()) {
			assertThat(rota).doesNotStartWith("/message").doesNotStartWith("/chat").doesNotStartWith("/api/envio")
				.doesNotStartWith("/api/canal").doesNotStartWith("/api/lembretes").doesNotContain("sendText");
		}
	}

	@Test
	void ca08_33_toda_rota_api_do_java_esta_no_openapi_do_python() throws Exception {
		String perfil = atendimento() ? "atendimento" : "pessoal";
		JsonNode paths = JSON.readTree(Files.readString(Path.of("docs/contrato/openapi-python-" + perfil + ".json"))).get("paths");
		var fora = new TreeSet<String>();
		for (String rota : rotasDoJava()) {
			String semBarra = rota.endsWith("/") ? rota.substring(0, rota.length() - 1) : rota;
			if (rota.startsWith("/api/") && !paths.has(rota) && !paths.has(semBarra)) {
				fora.add(rota);
			}
		}
		assertThat(fora).as("rotas /api/** do Java que o contrato do Python não tem").isEmpty();
	}
}
