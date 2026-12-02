package br.com.confirmia.assistente.atendimento;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

import org.springframework.core.io.ClassPathResource;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Os valores da spec 12b gerados pelo Python (src/test/resources/python/gerar_oraculo_12b.py): atendimento/oraculo-12b.json. */
public final class Oraculo12b {

	public static final JsonMapper JSON = JsonMapper.builder().build();
	private static JsonNode raiz;

	private Oraculo12b() {
	}

	static synchronized JsonNode secao(String nome) {
		if (raiz == null) {
			try (InputStream in = new ClassPathResource("atendimento/oraculo-12b.json").getInputStream()) {
				raiz = JSON.readTree(in);
			}
			catch (Exception erro) {
				throw new IllegalStateException(erro);
			}
		}
		return raiz.get(nome);
	}

	public static List<JsonNode> linhas(String nome) {
		var l = new ArrayList<JsonNode>();
		secao(nome).forEach(l::add);
		return l;
	}

	static Object objeto(JsonNode no) {
		return JSON.treeToValue(no, Object.class);
	}
}
