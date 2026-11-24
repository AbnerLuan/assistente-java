package br.com.confirmia.assistente.golden;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Spec 22c, CA22c.1: compara dois JSON como árvores, sem olhar a ordem das chaves (o painel não a observa); a ordem dos
 * elementos de lista conta. Reprova citando o caminho da primeira diferença, ex.: {@code $.itens[2].status}.
 */
public final class JsonComparador {

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private JsonComparador() {
	}

	/** Passa se os dois textos são o mesmo JSON, com as chaves em qualquer ordem; senão lança {@link AssertionError}. */
	public static void assertJsonIgual(String esperado, String atual) {
		var diferencas = diferencas(esperado, atual);
		if (!diferencas.isEmpty()) {
			throw new AssertionError("JSON diferente do esperado:\n  " + String.join("\n  ", diferencas)
					+ "\nesperado: " + resumo(esperado) + "\natual:    " + resumo(atual));
		}
	}

	/** As diferenças, uma por linha, cada uma começando pelo caminho; vazia se os JSON são iguais. */
	public static List<String> diferencas(String esperado, String atual) {
		var saida = new ArrayList<String>();
		comparar("$", JSON.readTree(esperado), JSON.readTree(atual), saida);
		return saida;
	}

	private static void comparar(String caminho, JsonNode esperado, JsonNode atual, List<String> saida) {
		if (esperado.isObject() && atual.isObject()) {
			var chaves = new TreeSet<String>();
			esperado.propertyNames().forEach(chaves::add);
			atual.propertyNames().forEach(chaves::add);
			for (String chave : chaves) {
				String filho = caminho + "." + chave;
				if (!esperado.has(chave)) {
					saida.add(filho + ": chave a mais (atual " + atual.get(chave) + ")");
				}
				else if (!atual.has(chave)) {
					saida.add(filho + ": chave faltando (esperado " + esperado.get(chave) + ")");
				}
				else {
					comparar(filho, esperado.get(chave), atual.get(chave), saida);
				}
			}
		}
		else if (esperado.isArray() && atual.isArray()) {
			int n = Math.max(esperado.size(), atual.size());
			for (int i = 0; i < n; i++) {
				String filho = caminho + "[" + i + "]";
				if (i >= esperado.size()) {
					saida.add(filho + ": elemento a mais (atual " + atual.get(i) + ")");
				}
				else if (i >= atual.size()) {
					saida.add(filho + ": elemento faltando (esperado " + esperado.get(i) + ")");
				}
				else {
					comparar(filho, esperado.get(i), atual.get(i), saida);
				}
			}
		}
		else if (!esperado.equals(atual)) {
			saida.add(caminho + ": esperado " + esperado + " mas veio " + atual);
		}
	}

	private static String resumo(String json) {
		return json.length() > 600 ? json.substring(0, 600) + "..." : json;
	}
}
