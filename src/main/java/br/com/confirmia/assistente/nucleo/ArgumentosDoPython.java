package br.com.confirmia.assistente.nucleo;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import tools.jackson.databind.JsonNode;

/**
 * A chamada {@code f(conversa, **entrada)} do Python (agentes.py:515): o que o interpretador diria de um argumento a mais, de
 * um que falta ou de {@code conversa} repetido. A ordem é a do CPython: cada chave do JSON, na ordem, antes dos que faltam.
 * Nenhum argumento do modelo escolhe a conversa (garantia 3): {@code conversa} no JSON é erro, nunca valor.
 */
public final class ArgumentosDoPython {

	/** Um parâmetro depois de {@code conversa}; {@code obrigatorio} é o que não tem valor padrão. */
	public record Parametro(String nome, boolean obrigatorio) {
	}

	private ArgumentosDoPython() {
	}

	public static Parametro obrigatorio(String nome) {
		return new Parametro(nome, true);
	}

	public static Parametro opcional(String nome) {
		return new Parametro(nome, false);
	}

	/** Os argumentos nomeados, na ordem dos parâmetros; lança com a mensagem do Python se a chamada não valeria. */
	public static Map<String, JsonNode> vincular(String funcao, List<Parametro> parametros, JsonNode entrada) {
		if (entrada == null || !entrada.isObject()) {
			throw new IllegalArgumentException("agentes." + funcao + "() argument after ** must be a mapping, not " + tipo(entrada));
		}
		for (String chave : entrada.propertyNames()) {
			if (chave.equals("conversa")) {
				throw new IllegalArgumentException(funcao + "() got multiple values for argument 'conversa'");
			}
			if (parametros.stream().noneMatch(p -> p.nome().equals(chave))) {
				throw new IllegalArgumentException(funcao + "() got an unexpected keyword argument " + PythonTexto.repr(chave));
			}
		}
		var faltam = new ArrayList<String>();
		var saida = new LinkedHashMap<String, JsonNode>();
		for (Parametro p : parametros) {
			if (entrada.has(p.nome())) {
				saida.put(p.nome(), entrada.get(p.nome()));
			}
			else if (p.obrigatorio()) {
				faltam.add(PythonTexto.repr(p.nome()));
			}
		}
		if (!faltam.isEmpty()) {
			throw new IllegalArgumentException(funcao + "() missing " + faltam.size() + " required positional argument"
					+ (faltam.size() == 1 ? "" : "s") + ": " + juntar(faltam));
		}
		return saida;
	}

	/** {@code 'a'}, {@code 'a' and 'b'}, {@code 'a', 'b', and 'c'}, como o CPython junta os nomes. */
	private static String juntar(List<String> nomes) {
		int n = nomes.size();
		if (n == 1) {
			return nomes.get(0);
		}
		if (n == 2) {
			return nomes.get(0) + " and " + nomes.get(1);
		}
		return String.join(", ", nomes.subList(0, n - 1)) + ", and " + nomes.get(n - 1);
	}

	/** O {@code type(x).__name__} de um valor JSON. */
	public static String tipo(JsonNode valor) {
		if (valor == null || valor.isNull() || valor.isMissingNode()) {
			return "NoneType";
		}
		if (valor.isArray()) {
			return "list";
		}
		if (valor.isObject()) {
			return "dict";
		}
		if (valor.isBoolean()) {
			return "bool";
		}
		if (valor.isString()) {
			return "str";
		}
		return valor.isIntegralNumber() ? "int" : "float";
	}
}
