package br.com.confirmia.assistente.atendimento;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

import org.springframework.core.io.ClassPathResource;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Os valores da spec 13a gerados pelo Python (src/test/resources/python/gerar_oraculo_13a.py): atendimento/oraculo-13a.json. */
final class Oraculo13a {

	static final JsonMapper JSON = JsonMapper.builder().build();
	static final String MARCA = "SEGREDOMARCADO";
	private static JsonNode raiz;

	private Oraculo13a() {
	}

	static synchronized JsonNode secao(String nome) {
		if (raiz == null) {
			try (InputStream in = new ClassPathResource("atendimento/oraculo-13a.json").getInputStream()) {
				raiz = JSON.readTree(in);
			}
			catch (Exception erro) {
				throw new IllegalStateException(erro);
			}
		}
		return raiz.get(nome);
	}

	static List<JsonNode> linhas(String nome) {
		var l = new ArrayList<JsonNode>();
		secao(nome).forEach(l::add);
		return l;
	}

	static Object objeto(JsonNode no) {
		return JSON.treeToValue(no, Object.class);
	}

	/** O texto do nó ou null quando é JSON null. */
	static String texto(JsonNode no) {
		return no == null || no.isNull() ? null : no.asString();
	}
}
