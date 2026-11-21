package br.com.confirmia.assistente.atendimento;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.springframework.core.io.ClassPathResource;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Os valores esperados da spec 12a gerados rodando o Python do C:\Git\pessoal\assistente-py\.venv (com -I) sobre
 * modulos/atendimento/{comandos,horario,modos,retencao,transferencia}.py: src/test/resources/atendimento/oraculo-python.json.
 * Cada seção é uma lista de linhas [entrada..., saída].
 */
final class OraculoDoPython {

	static final JsonMapper JSON = JsonMapper.builder().build();
	private static JsonNode raiz;

	private OraculoDoPython() {
	}

	static synchronized JsonNode secao(String nome) {
		if (raiz == null) {
			try (InputStream in = new ClassPathResource("atendimento/oraculo-python.json").getInputStream()) {
				raiz = JSON.readTree(in);
			}
			catch (Exception erro) {
				throw new IllegalStateException(erro);
			}
		}
		return raiz.get(nome);
	}

	static List<JsonNode> linhas(String nome) {
		var lista = new ArrayList<JsonNode>();
		secao(nome).forEach(lista::add);
		return lista;
	}

	static Stream<JsonNode> stream(String nome) {
		return linhas(nome).stream();
	}

	/** O valor JSON como objeto Java simples (Map, List, String, Integer, Boolean, null), como o json.loads do Python. */
	static Object comoObjeto(JsonNode no) {
		return JSON.treeToValue(no, Object.class);
	}
}
